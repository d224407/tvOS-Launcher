package com.techgenius.tvoslauncher

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

/**
 * Couch-TV "Night scenes" Home Screen layout and interactions:
 * - Multi-layer scene background with giant refractive glass clock & foreground depth cutouts
 * - Top-left profile pill switcher ("Person 1 | Person 2")
 * - Top-right frosted glass Moon sleep timer / quick controls button
 * - "Keep watching" horizontal frosted glass notification cards with artwork & progress bars
 * - Bottom frosted glass dock with rounded-square app icons, Settings gear popup, and More (...)
 */
class SceneHome(val host: MainActivity) {
    val sceneView: Scenes.SceneView?
    val overlay: FrameLayout?
    /** Continue-watching / QR-login popups shown above the Nuvio and Stremio dock tiles. */
    val watchPopups: MutableList<WatchPopup?> = ArrayList<WatchPopup?>()

    internal var whoBar: SceneShortcut? = null
    internal var weatherBtn: SceneShortcut? = null
    internal var searchBtn: SceneShortcut? = null
    internal var moonBtn: SceneShortcut? = null

    var shelfBox: LinearLayout? = null
    var shelfHeader: TextView? = null
    var shelfScroll: android.widget.HorizontalScrollView? = null
    var shelfRow: LinearLayout? = null
    val shelfCards: MutableList<View?> = ArrayList<View?>()
    var dashboardBox: FrameLayout? = null
    val dashboardCards: MutableList<View?> = ArrayList<View?>()
    private var focusedDashboardIdx = 0
    private var dashboardHiding: Boolean = false
    private val pkgWatchCache =
        java.util.concurrent.ConcurrentHashMap<String?, List<WatchCardData?>?>()
    private val shelfThumbs = android.util.LruCache<String?, Bitmap?>(32)
    private var activeShelfTile: View? = null
    private var activeShelfPkg: String? = null
    private var shelfLoadGen = 0
    val nuvioCloud: NuvioCloud?
    val stremioCloud: StremioCloud?

    var dockContainer: LinearLayout? = null
    var dockBox: LinearLayout? = null
    internal var dockLabel: DockHint? = null
    val dockTiles: MutableList<View?> = ArrayList<View?>()
    val dockEntries: MutableList<MainActivity.AppEntry?> = ArrayList<MainActivity.AppEntry?>()
    private val dockRowTileIndices = ArrayList<List<Int>?>()
    private val dockTileRowOf = ArrayList<Int>()
    private val dockVisualToBucketRow = ArrayList<Int>()
    private var cwSourceDockIdx = -1
    private var cwSourceDockRow = -1

    private val logoCache = HashMap<String?, Bitmap?>()
    private val demoArt1: Bitmap? = null
    private val demoArt2: Bitmap? = null
    private val demoArt3: Bitmap? = null

    var moreExpanded = false
    var backDownInHome = false
    var focusedDockIdx = 0
    var focusedShelfIdx = 0
    var moveDockIdx = -1
    var currentDockCols = 12
    var currentMaxSingleRowApps = 10
    var moveWiggle: ObjectAnimator? = null
    var sheetLayer: FrameLayout? = null
    var sheetReturnFocus: View? = null

    /** Uptime until which Continue Watching rows show/hide instantly (set on resume). */
    private var suppressCwAnimUntil: Long = 0

    private val dockClearTopPx: Int
        get() {
            var rows =
                if (dockRowTileIndices.isEmpty()) Scenes.getDockRows(host)
                else dockRowTileIndices.size
            rows = Math.max(1, Math.min(3, rows))
            val scale = Scenes.getDockScaleFactor(host)
            val tileSize = Math.max(dp(26f), Math.round(dp(54f) * scale))
            val tileGap = Math.max(dp(4f), Math.round(dp(10f) * scale))
            val padV = Math.max(dp(6f), Math.round(dp(10f) * scale))
            val dockBoxH = 2 * padV + rows * tileSize + Math.max(0, rows - 1) * tileGap
            val tooltipH = if (Scenes.isDockNamesShown(host)) (dp(26f) + dp(5f) + dp(5f)) else 0
            return host.screenH - dp(14f) - dockBoxH - tooltipH
        }

    val shelfTopPx: Int
        get() {
            val dockClearTop = dockClearTopPx
            val cardAreaH = dp(96f)
            val dockPadAbove = dp(4f)
            return Math.max(
                dp(176f),
                Math.min(dp(SHELF_TOP_DP), dockClearTop - dockPadAbove - cardAreaH),
            )
        }

    // Widget cards are taller than CW cards (6dp top pad + 96dp card height = 102dp visual bottom).
    // Reserve 14dp clean breathing space above the dock (and above the app title tooltip when
    // shown).
    val dashboardTopPx: Int
        get() {
            val dockClearTop = dockClearTopPx
            val widgetVisualH = dp(102f)
            val desiredGap = dp(14f)
            val defaultTop = dp(SHELF_TOP_DP) - dp(2f)
            return Math.max(
                dp(166f),
                Math.min(defaultTop, dockClearTop - desiredGap - widgetVisualH),
            )
        }

    val isDashboardShowing: Boolean
        get() {
            return dashboardBox != null &&
                dashboardBox!!.getVisibility() == View.VISIBLE &&
                !dashboardHiding &&
                !dashboardCards.isEmpty()
        }

    private val isAnyAppDockTileFocused: Boolean
        get() {
            val f = host.getCurrentFocus()
            if (f == null) return false
            val idx = dockTiles.indexOf(f)
            if (idx < 0 || idx >= dockEntries.size) return false
            val a = dockEntries.get(idx)
            return (a != null &&
                GEAR_KEY != a.key &&
                MORE_KEY != a.key &&
                a.pkg != null &&
                !a.pkg!!.isEmpty())
        }

    private var pendingDockFocusSync: Runnable? = null

    private var shelfHiding: Boolean = false

    /** Whether the Keep Watching shelf is on screen (and not fading away). */
    val isShelfShowing: Boolean
        get() {
            return shelfBox != null &&
                shelfBox!!.getVisibility() == View.VISIBLE &&
                !shelfHiding &&
                !shelfCards.isEmpty()
        }

    val isAnyPopupShowing: Boolean
        get() {
            for (p in watchPopups) if (p!!.isShowing) return true
            return false
        }

    private var lastWatchSig: String? = ""

    private val isAnyDockTileFocused: Boolean
        get() {
            val f = host.getCurrentFocus()
            return f != null && dockTiles.contains(f)
        }

    val isSheetOpen: Boolean
        get() {
            return sheetLayer != null
        }

    class WatchCardData {
        var key: String? = null
        var pkg: String? = null
        var appName: String? = null
        var title: String? = null
        var subtitle: String? = null
        var progress: Float = 0.toFloat()
        var thumb: Bitmap? = null
        var backdropUrl: String? = null
        var sourceItem: Suggestions.Item? = null
        var removable: Boolean = false
    }

    init {
        this.focusedDockIdx = host.prefs!!.getInt("last_dock_idx", 0)
        this.sceneView = Scenes.SceneView(host)
        this.sceneView.setOnSceneChangedListener({ bg ->
            if (bg != null && Scenes.isScenesLook(host)) {
                host.io.execute({
                    val blurred = Ui.glassBackdrop(bg, 192, 108)
                    host.handler.post({
                        if (blurred != null && Scenes.isScenesLook(host)) {
                            host.glassBg = blurred
                            host.invalidateGlass()
                            invalidateSceneGlass()
                        }
                    })
                })
            }
        })

        this.overlay = FrameLayout(host)
        this.overlay.setClipChildren(false)
        this.overlay.setClipToPadding(false)

        buildTopBar()
        buildKeepWatchingShelf()
        buildDashboardBox()
        buildBottomDock()
        nuvioCloud = NuvioCloud(host)
        stremioCloud = StremioCloud(host)
        watchPopups.add(WatchPopup(this, nuvioCloud))
        watchPopups.add(WatchPopup(this, stremioCloud))
    }

    /** The continue-watching popup for a dock tile's app, or null when it has none. */
    fun watchPopupFor(pkg: String?): WatchPopup? {
        for (p in watchPopups) if (p!!.owns(pkg)) return p
        return null
    }

    /** DPAD Up on a dock tile: moves into that tile's popup row, if one is open. */
    private fun focusWatchPopupRow(tile: View?): Boolean {
        for (p in watchPopups) if (p!!.focusRow(tile)) return true
        return false
    }

    /** @param returnedFrom package of the app the launcher opened before this resume, or null. */
    fun onWatchPopupsResume(returnedFrom: String?) {
        // Home pressed / launcher resumed: rows reappear in place, without the entrance slide.
        suppressCwAnimUntil = android.os.SystemClock.uptimeMillis() + 700L
        for (p in watchPopups) p!!.onLauncherResume(returnedFrom != null && p.owns(returnedFrom))
    }

    fun cwAnimSuppressed(): Boolean {
        return android.os.SystemClock.uptimeMillis() < suppressCwAnimUntil
    }

    fun onWatchPopupsPause() {
        if (pendingDockFocusSync != null) {
            cancelPendingDockFocusSync()
            host.prefs!!.edit()!!.putInt("last_dock_idx", focusedDockIdx)!!.apply()
        }
        for (p in watchPopups) p!!.onLauncherPause()
        // Keep the shelf exactly as it is: on Home / return the focused tile is usually the same,
        // and Android won't re-fire its focus listener, so hiding here made the row slide in again.
        if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
            shelfBox!!.animate()!!.cancel()
            if (shelfHiding) {
                hideShelfImmediate()
            } else {
                shelfBox!!.setAlpha(1f)
                shelfBox!!.setTranslationY(0f)
            }
        }
    }

    fun invalidateSceneGlass() {
        if (whoBar != null) whoBar!!.invalidate()
        if (weatherBtn != null) weatherBtn!!.invalidate()
        if (searchBtn != null) searchBtn!!.invalidate()
        if (moonBtn != null) moonBtn!!.invalidate()
        if (dockBox != null) dockBox!!.invalidate()
        for (c in shelfCards) c!!.invalidate()
        for (c in dashboardCards) c!!.invalidate()
        for (p in watchPopups) p!!.invalidateGlass()
    }

    fun clearTransientMemory() {
        shelfThumbs.evictAll()
        for (p in watchPopups) p!!.clearTransientMemory()
        if (dashboardBox != null && dashboardBox!!.getVisibility() != View.VISIBLE) {
            dashboardBox!!.removeAllViews()
            dashboardCards.clear()
        }
    }

    fun release() {
        cancelPendingDockFocusSync()
        stopDockWiggle()
        clearTransientMemory()
        for (p in watchPopups) p!!.release()
    }

    private fun dp(u: Float): Int {
        return host.dp(u)
    }

    // ---------------------------------------------------------------- Top Bar (Profile pill &
    // Control Panel in top-right)

    private fun buildTopBar() {
        val topRightRow = LinearLayout(host)
        topRightRow.setOrientation(LinearLayout.HORIZONTAL)
        topRightRow.setGravity(Gravity.CENTER_VERTICAL)
        topRightRow.setClipChildren(false)
        topRightRow.setClipToPadding(false)
        val grow = dp(6f)
        topRightRow.setPadding(grow, grow, grow, grow)

        // Top-right Profile Switcher Pill (next to Control Panel button; hidden if only 1 person)
        whoBar =
            SceneShortcut(this, "person", I18n.resourceString(host, R.string.text_switch_profile))
        whoBar!!.setOnClickListener({ v ->
            val ps = Profiles.list(host)
            if (ps.size == 2) {
                val cur = Profiles.current(host)!!.id
                val nextProfile = if (ps.get(0)!!.id == cur) ps.get(1) else ps.get(0)
                PinLock.guardProfileSwitch(
                    host,
                    nextProfile,
                    false,
                    {
                        host.switchProfile(nextProfile!!.id!!)
                        whoBar!!.requestFocus()
                    },
                )
            } else {
                host.showProfilePicker(false)
            }
        })
        whoBar!!.setOnLongClickListener({ v ->
            host.showProfilePicker(false)
            true
        })

        val wlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        wlp.rightMargin = dp(10f)
        topRightRow.addView(whoBar, wlp)
        refreshWhoBar()

        // Top-right Weather Shortcut Button (icon only; opens 5-day forecast UI like Classic Home)
        val mSize = dp(42f)
        weatherBtn =
            SceneShortcut(
                this,
                "cloud",
                I18n.resourceString(host, R.string.text_weather_forecast_1f637b),
            )
        weatherBtn!!.setOnClickListener({ v -> host.showWeather() })
        weatherBtn!!.setOnLongClickListener({ v ->
            host.showWeather()
            true
        })

        val wxlp = LinearLayout.LayoutParams(mSize, mSize)
        wxlp.rightMargin = dp(10f)
        topRightRow.addView(weatherBtn, wxlp)
        refreshWeatherBtn()

        // Top-right Search Shortcut Button (next to Weather, beside Control Panel)
        searchBtn =
            SceneShortcut(this, "search", I18n.resourceString(host, R.string.text_search_946f53))
        searchBtn!!.setOnClickListener({ v -> host.showSearch(null) })
        searchBtn!!.setOnLongClickListener({ v ->
            host.showSearch(null)
            true
        })

        val sxlp = LinearLayout.LayoutParams(mSize, mSize)
        sxlp.rightMargin = dp(10f)
        topRightRow.addView(searchBtn, sxlp)
        refreshSearchBtn()

        // Top-right Control Panel Button
        moonBtn =
            SceneShortcut(this, "controls", I18n.resourceString(host, R.string.text_control_center))
        moonBtn!!.setOnClickListener({ v -> host.showControlCenter() })
        moonBtn!!.setOnLongClickListener({ v ->
            host.showControlCenter()
            true
        })

        val mlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, mSize)
        topRightRow.addView(moonBtn, mlp)
        refreshMoonBtn()

        val trlp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            )
        trlp.rightMargin = dp(40f) - grow
        trlp.topMargin = dp(28f) - grow
        overlay!!.addView(topRightRow, trlp)
    }

    fun refreshWhoBar() {
        if (whoBar == null) return
        whoBar!!.refreshPeople()
    }

    fun refreshWeatherBtn() {
        if (weatherBtn == null) return
        val show = isWeatherShortcutEnabled(host) && Weather.enabled(host)
        weatherBtn!!.setVisibility(if (show) View.VISIBLE else View.GONE)
    }

    fun refreshSearchBtn() {
        if (searchBtn == null) return
        val show = isSearchShortcutEnabled(host)
        searchBtn!!.setVisibility(if (show) View.VISIBLE else View.GONE)
    }

    fun refreshMoonBtn() {
        if (moonBtn == null) return
        val left = SleepReceiver.timerLeft(host)
        moonBtn!!.countdown =
            if (left > 0) left.toString() + I18n.resourceString(host, R.string.text_m) else ""
    }

    fun updateShelfAndDashboardTopMargin() {
        val topPx = shelfTopPx
        if (shelfBox != null && shelfBox!!.getLayoutParams() is FrameLayout.LayoutParams) {
            val slp = shelfBox!!.getLayoutParams() as FrameLayout.LayoutParams?
            if (slp!!.topMargin != topPx) {
                slp.topMargin = topPx
                shelfBox!!.setLayoutParams(slp)
            }
        }
        if (dashboardBox != null && dashboardBox!!.getLayoutParams() is FrameLayout.LayoutParams) {
            val dlp = dashboardBox!!.getLayoutParams() as FrameLayout.LayoutParams?
            val dbTop = dashboardTopPx
            if (dlp!!.topMargin != dbTop) {
                dlp.topMargin = dbTop
                dashboardBox!!.setLayoutParams(dlp)
            }
        }
    }

    private fun buildKeepWatchingShelf() {
        val pad = dp(SHELF_HEADER_GAP_DP)
        shelfBox =
            object : LinearLayout(host) {
                public override fun hasOverlappingRendering(): Boolean {
                    return false
                }
            }
        shelfBox!!.setOrientation(LinearLayout.VERTICAL)
        shelfBox!!.setClipChildren(false)
        shelfBox!!.setClipToPadding(false)
        shelfBox!!.setVisibility(View.GONE)

        shelfHeader = TextView(host)
        Ui.textSize(shelfHeader!!, 11.5f)
        shelfHeader!!.setTypeface(Ui.font(host, "semibold"))
        shelfHeader!!.setTextColor(-0x380b0b0a)
        shelfHeader!!.setShadowLayer(dp(6f).toFloat(), 0f, dp(1f).toFloat(), -0x80000000)
        shelfHeader!!.setText(I18n.resourceString(host, R.string.text_continue_watching_5df929))
        val hlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        hlp.bottomMargin = 0
        hlp.leftMargin = pad + dp(2f)
        shelfBox!!.addView(shelfHeader, hlp)

        shelfRow =
            object : LinearLayout(host) {
                public override fun hasOverlappingRendering(): Boolean {
                    return false
                }
            }
        shelfRow!!.setOrientation(LinearLayout.HORIZONTAL)
        shelfRow!!.setClipChildren(false)
        shelfRow!!.setClipToPadding(false)
        shelfRow!!.setPadding(pad, pad, pad, pad)

        shelfScroll = android.widget.HorizontalScrollView(host)
        shelfScroll!!.setHorizontalScrollBarEnabled(false)
        shelfScroll!!.setOverScrollMode(View.OVER_SCROLL_NEVER)
        shelfScroll!!.setFocusable(false)
        shelfScroll!!.setClipChildren(false)
        shelfScroll!!.setClipToPadding(false)
        shelfScroll!!.addView(
            shelfRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        shelfBox!!.addView(
            shelfScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val slp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            )
        slp.leftMargin = dp(SHELF_LEFT_DP) - pad
        slp.rightMargin = dp(SHELF_LEFT_DP) - pad
        slp.topMargin = shelfTopPx
        overlay!!.addView(shelfBox, slp)
    }

    private fun buildDashboardBox() {
        dashboardBox =
            object : FrameLayout(host) {
                public override fun hasOverlappingRendering(): Boolean {
                    return false
                }
            }
        dashboardBox!!.setClipChildren(false)
        dashboardBox!!.setClipToPadding(false)
        dashboardBox!!.setVisibility(View.GONE)
        val dlp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            )
        dlp.leftMargin = dp(SHELF_LEFT_DP)
        dlp.rightMargin = dp(SHELF_LEFT_DP)
        dlp.topMargin = dashboardTopPx
        overlay!!.addView(dashboardBox, dlp)
    }

    fun syncDashboardIfFocusChanged() {
        if (host.menuLayer != null || pendingDockFocusSync != null) {
            return
        }
        if (
            !HomeDashboard.isEnabled(host) || moreExpanded || moveDockIdx >= 0 || sheetLayer != null
        ) {
            hideDashboard()
            return
        }
        val f = host.getCurrentFocus()
        if (f != null && dashboardCards.contains(f)) {
            return
        }
        if (
            (isAnyAppDockTileFocused && !HomeDashboard.isShowWhenNoCw(host)) ||
                isShelfShowing ||
                isAnyPopupShowing
        ) {
            hideDashboard()
        } else {
            showDashboard()
        }
    }

    fun refreshDashboard() {
        if (!HomeDashboard.isEnabled(host)) {
            if (dashboardBox != null) dashboardBox!!.removeAllViews()
            dashboardCards.clear()
            hideDashboardImmediate()
            return
        }
        if (isDashboardShowing) {
            populateDashboard(true)
        } else {
            if (dashboardBox != null) dashboardBox!!.removeAllViews()
            dashboardCards.clear()
            syncDashboardIfFocusChanged()
        }
    }

    fun refreshDashboardInPlace() {
        if (!HomeDashboard.isEnabled(host)) {
            if (dashboardBox != null) dashboardBox!!.removeAllViews()
            dashboardCards.clear()
            hideDashboardImmediate()
            return
        }
        if (
            dashboardBox != null && dashboardBox!!.getChildCount() > 0 && !dashboardCards.isEmpty()
        ) {
            HomeDashboard.refreshCardsInPlace(dashboardCards)
            if (!isDashboardShowing) {
                syncDashboardIfFocusChanged()
            }
            return
        }
        syncDashboardIfFocusChanged()
    }

    fun showDashboard() {
        if (
            dashboardBox == null ||
                !HomeDashboard.isEnabled(host) ||
                moreExpanded ||
                moveDockIdx >= 0 ||
                sheetLayer != null
        ) {
            hideDashboard()
            return
        }
        if (
            dashboardBox!!.getVisibility() == View.VISIBLE &&
                !dashboardHiding &&
                !dashboardCards.isEmpty()
        ) {
            return
        }
        if (dashboardBox!!.getChildCount() > 0 && !dashboardCards.isEmpty()) {
            val wasHiding = dashboardHiding
            dashboardHiding = false
            dashboardBox!!.animate()!!.cancel()
            dashboardBox!!.setVisibility(View.VISIBLE)
            if (cwAnimSuppressed()) {
                dashboardBox!!.setAlpha(1f)
                dashboardBox!!.setTranslationY(0f)
            } else {
                if (!wasHiding) {
                    dashboardBox!!.setAlpha(0f)
                    dashboardBox!!.setTranslationY(dp(8f).toFloat())
                }
                dashboardBox!!
                    .animate()!!
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(180)
                    .setInterpolator(MainActivity.LIFT)
                    .withEndAction(null)
                    .start()
            }
            return
        }
        populateDashboard(false)
    }

    private fun populateDashboard(keepFocus: Boolean) {
        if (dashboardBox == null) return
        val focusedIdx = if (keepFocus) dashboardCards.indexOf(host.getCurrentFocus()) else -1
        dashboardBox!!.removeAllViews()
        dashboardCards.clear()
        val row =
            HomeDashboard.buildDashboardView(
                host,
                host.glassSource,
                host.screenW,
                host.screenH,
                host.unit,
                dashboardCards,
            )
        if (row == null || dashboardCards.isEmpty()) {
            hideDashboardImmediate()
            return
        }
        for (i in dashboardCards.indices) {
            val cardIdx = i
            val card = dashboardCards.get(i)
            val prev = card!!.getOnFocusChangeListener()
            card.setOnFocusChangeListener({ v, has ->
                if (has) focusedDashboardIdx = cardIdx
                if (prev != null) prev.onFocusChange(v, has)
                if (!has) overlay!!.post(Runnable({ this.syncDashboardIfFocusChanged() }))
            })
        }
        if (focusedDashboardIdx >= dashboardCards.size) {
            focusedDashboardIdx = Math.max(0, dashboardCards.size - 1)
        }
        dashboardBox!!.addView(
            row,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val wasVisible = dashboardBox!!.getVisibility() == View.VISIBLE && !dashboardHiding
        dashboardHiding = false
        dashboardBox!!.animate()!!.cancel()
        dashboardBox!!.setVisibility(View.VISIBLE)
        if (wasVisible || cwAnimSuppressed()) {
            dashboardBox!!.setAlpha(1f)
            dashboardBox!!.setTranslationY(0f)
        } else {
            dashboardBox!!.setAlpha(0f)
            dashboardBox!!.setTranslationY(dp(8f).toFloat())
            dashboardBox!!
                .animate()!!
                .alpha(1f)
                .translationY(0f)
                .setDuration(180)
                .setInterpolator(MainActivity.LIFT)
                .withEndAction(null)
                .start()
        }
        if (focusedIdx >= 0 && !dashboardCards.isEmpty()) {
            dashboardCards.get(Math.min(focusedIdx, dashboardCards.size - 1))!!.requestFocus()
        }
    }

    private fun focusRememberedDashboardCard() {
        if (dashboardCards.isEmpty()) return
        val idx = Math.max(0, Math.min(focusedDashboardIdx, dashboardCards.size - 1))
        focusedDashboardIdx = idx
        val target = dashboardCards.get(idx)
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

    fun hideDashboardImmediate() {
        dashboardHiding = false
        if (dashboardBox != null) {
            dashboardBox!!.animate()!!.cancel()
            dashboardBox!!.setAlpha(1f)
            dashboardBox!!.setTranslationY(0f)
            dashboardBox!!.setVisibility(View.GONE)
        }
    }

    fun hideDashboard() {
        if (cwAnimSuppressed()) {
            hideDashboardImmediate()
            return
        }
        if (dashboardBox == null || dashboardBox!!.getVisibility() != View.VISIBLE) {
            dashboardHiding = false
            if (dashboardBox != null) {
                dashboardBox!!.setVisibility(View.GONE)
            }
            return
        }
        if (dashboardHiding) return
        dashboardHiding = true
        dashboardBox!!.animate()!!.cancel()
        dashboardBox!!
            .animate()!!
            .alpha(0f)
            .translationY(dp(6f).toFloat())
            .setDuration(130)
            .withEndAction({
                if (dashboardHiding) {
                    dashboardHiding = false
                    dashboardBox!!.setVisibility(View.GONE)
                    dashboardBox!!.setTranslationY(0f)
                }
            })
            .start()
    }

    fun refreshKeepWatching() {
        if (shelfRow == null) return
        shelfHeader!!.setText(I18n.resourceString(host, R.string.text_continue_watching_5df929))
        if (!host.cwEnabled() || moreExpanded) {
            pkgWatchCache.clear()
            hideShelf()
            return
        }
        val curPkg = activeShelfPkg
        val dockPkgs = ArrayList<String?>()
        for (e in dockEntries) {
            if (
                (e != null &&
                    e.pkg != null &&
                    !e.pkg!!.isEmpty() &&
                    GEAR_KEY != e.key &&
                    MORE_KEY != e.key)
            ) {
                val p = watchPopupFor(e.pkg)
                if (p == null) {
                    dockPkgs.add(e.pkg)
                }
            }
        }
        val gen = ++shelfLoadGen
        host.io.execute({
            if (curPkg != null && !curPkg.isEmpty()) {
                val curCards = loadWatchCardsForPackage(curPkg)
                pkgWatchCache.put(curPkg, curCards)
                host.handler.post({
                    if (gen != shelfLoadGen || curPkg != activeShelfPkg) return@post
                    populateWatchRow(curPkg, curCards)
                })
            }
            for (p in dockPkgs) {
                if (p == curPkg) continue
                val cards = loadWatchCardsForPackage(p)
                pkgWatchCache.put(p!!, cards)
                for (cd in cards) {
                    if (
                        cd!!.thumb == null && cd.backdropUrl != null && !cd.backdropUrl!!.isEmpty()
                    ) {
                        val b = Suggestions.image(host, cd.backdropUrl, "w300", 240)
                        if (b != null) {
                            shelfThumbs.put(cd.backdropUrl, b)
                            cd.thumb = b
                        }
                    }
                }
            }
        })
    }

    private fun cancelPendingDockFocusSync() {
        if (pendingDockFocusSync != null) {
            overlay!!.removeCallbacks(pendingDockFocusSync)
            pendingDockFocusSync = null
        }
    }

    private fun flushPendingDockFocusSync() {
        if (pendingDockFocusSync != null) {
            val r = pendingDockFocusSync
            overlay!!.removeCallbacks(r)
            pendingDockFocusSync = null
            r!!.run()
        }
    }

    private fun scheduleDockFocusSync(
        tile: View?,
        a: MainActivity.AppEntry?,
        isGear: Boolean,
        isMore: Boolean,
        popup: WatchPopup?,
    ) {
        cancelPendingDockFocusSync()
        pendingDockFocusSync = Runnable {
            pendingDockFocusSync = null
            if (host.getCurrentFocus() !== tile) return@Runnable
            host.prefs!!.edit()!!.putInt("last_dock_idx", focusedDockIdx)!!.apply()
            if (popup != null) popup.onTileFocus(tile, a!!.pkg, moveDockIdx < 0)
            onDockTileFocusForShelf(tile, a, isGear, isMore, popup, true)
        }
        overlay!!.postDelayed(pendingDockFocusSync, 150L)
    }

    fun onDockTileFocusForShelf(
        tile: View?,
        a: MainActivity.AppEntry?,
        isGear: Boolean,
        isMore: Boolean,
        popup: WatchPopup?,
        has: Boolean,
    ) {
        if (has) {
            if (isGear || isMore || a == null || a.pkg == null || a.pkg!!.isEmpty()) {
                hideShelf()
                showDashboard()
                return
            }
            if (moveDockIdx >= 0 || moreExpanded || (popup != null && popup.isShowing)) {
                hideDashboard()
                hideShelf()
                return
            }
            if (!host.cwEnabled()) {
                hideShelf()
                if (HomeDashboard.isShowWhenNoCw(host)) {
                    showDashboard()
                } else {
                    hideDashboard()
                }
                return
            }
            showShelfForPackage(tile, a.pkg)
        } else {
            overlay!!.post(Runnable({ this.hideShelfIfFocusLeft() }))
            overlay.post(Runnable({ this.syncDashboardIfFocusChanged() }))
        }
    }

    private fun showShelfForPackage(tile: View?, pkg: String?) {
        activeShelfTile = tile
        activeShelfPkg = pkg
        shelfHeader!!.setText(I18n.resourceString(host, R.string.text_continue_watching_5df929))
        val cached = pkgWatchCache.get(pkg)
        if (cached != null && !cached.isEmpty()) {
            hideDashboard()
            populateWatchRow(pkg, cached)
        } else if (cached != null) {
            animateShelfOut()
            if (HomeDashboard.isShowWhenNoCw(host)) {
                showDashboard()
            } else {
                hideDashboard()
            }
        } else if (!HomeDashboard.isShowWhenNoCw(host)) {
            hideDashboard()
        }
        val gen = ++shelfLoadGen
        val targetPkg = pkg
        host.io.execute({
            val fresh = loadWatchCardsForPackage(targetPkg)
            pkgWatchCache.put(targetPkg!!, fresh)
            host.handler.post({
                if (gen != shelfLoadGen || targetPkg != activeShelfPkg) return@post
                populateWatchRow(targetPkg, fresh)
            })
        })
    }

    private fun hideShelfIfFocusLeft() {
        val f = host.getCurrentFocus()
        if (
            (f != null &&
                ((f === activeShelfTile ||
                    shelfCards.contains(f) ||
                    host.menuLayer != null ||
                    sheetLayer != null)))
        ) {
            return
        }
        if (f != null && dockTiles.contains(f)) {
            return
        }
        hideShelf()
    }

    fun hideShelf() {
        // A continue-watching popup took over (or the launcher just resumed): swap instantly.
        if (isAnyPopupShowing || cwAnimSuppressed()) {
            hideShelfImmediate()
            return
        }
        activeShelfTile = null
        activeShelfPkg = null
        animateShelfOut()
    }

    fun isOtherPopupShowing(self: WatchPopup?): Boolean {
        for (p in watchPopups) if (p != self && p!!.isShowing) return true
        return false
    }

    fun hideShelfImmediate() {
        activeShelfTile = null
        activeShelfPkg = null
        lastWatchSig = ""
        shelfHiding = false
        if (shelfRow != null) shelfRow!!.removeAllViews()
        shelfCards.clear()
        if (shelfBox != null) {
            shelfBox!!.animate()!!.cancel()
            shelfBox!!.setAlpha(1f)
            shelfBox!!.setTranslationY(0f)
            shelfBox!!.setVisibility(View.GONE)
        }
    }

    private fun animateShelfOut() {
        lastWatchSig = ""
        shelfCards.clear()
        if (shelfBox == null || shelfBox!!.getVisibility() != View.VISIBLE) {
            shelfHiding = false
            if (shelfRow != null) shelfRow!!.removeAllViews()
            if (shelfBox != null) shelfBox!!.setVisibility(View.GONE)
            return
        }
        if (shelfHiding) return
        shelfHiding = true
        shelfBox!!.animate()!!.cancel()
        shelfBox!!
            .animate()!!
            .alpha(0f)
            .translationY(dp(8f).toFloat())
            .setDuration(140)
            .withEndAction({
                if (shelfHiding) {
                    shelfHiding = false
                    shelfBox!!.setVisibility(View.GONE)
                    shelfBox!!.setTranslationY(0f)
                    if (shelfRow != null) shelfRow!!.removeAllViews()
                }
            })
            .start()
    }

    fun loadWatchCardsForPackage(pkg: String?): List<WatchCardData?> {
        val out = ArrayList<WatchCardData?>()
        if (pkg == null || pkg.isEmpty()) return out
        var cloud: WatchCloud? = null
        if (nuvioCloud != null && nuvioCloud.ownsPackage(pkg)) cloud = nuvioCloud
        else if (stremioCloud != null && stremioCloud.ownsPackage(pkg)) cloud = stremioCloud
        if (cloud != null && cloud.popupEnabled() && cloud.isSignedIn()) {
            try {
                var cloudItems: List<WatchCloud.Item?>? = cloud.loadCache(cloud.profile())
                if (cloudItems == null || cloudItems.isEmpty()) {
                    cloudItems = cloud.continueWatching(cloud.profile(), MAX_SHELF_ITEMS)
                }
                if (cloudItems != null) {
                    val appName = host.appLabel(pkg)
                    for (it in cloudItems) {
                        if (out.size >= MAX_SHELF_ITEMS) break
                        val c = WatchCardData()
                        c.key =
                            cloud.name()!!.toLowerCase(java.util.Locale.ROOT) + ":" + it!!.contentId
                        c.pkg = pkg
                        c.appName = appName
                        c.title =
                            if ((it.title == null || it.title!!.isEmpty()))
                                (if (it.isSeries) I18n.resourceString(host, R.string.text_series)
                                else I18n.resourceString(host, R.string.text_movie))
                            else it.title
                        val sub = StringBuilder()
                        if (it.season >= 0 && it.episode >= 0)
                            sub.append('S').append(it.season).append(" · E").append(it.episode)
                        else if (it.episode >= 0) sub.append('E').append(it.episode)
                        val leftMin = Math.max(0, it.duration - it.position) / 60_000L
                        if (it.upNext) {
                            if (sub.length > 0) sub.append(" · ")
                            sub.append(I18n.resourceString(host, R.string.text_up_next))
                        } else if (leftMin > 0) {
                            if (sub.length > 0) sub.append(" · ")
                            sub.append(leftMin)
                                .append(I18n.resourceString(host, R.string.text_min_left))
                        }
                        if (sub.length == 0)
                            sub.append(I18n.resourceString(host, R.string.text_resume_playback))
                        c.subtitle = sub.toString()
                        c.progress = Math.max(0.05, Math.min(1.0, it.fraction())).toFloat()
                        val base = it.baseId()
                        c.backdropUrl =
                            if ((base != null && base.startsWith("tt")))
                                "https://images.metahub.space/background/medium/" + base + "/img"
                            else it.poster
                        if (c.backdropUrl != null && !c.backdropUrl!!.isEmpty()) {
                            c.thumb = shelfThumbs.get(c.backdropUrl)
                        }
                        out.add(c)
                    }
                    if (!out.isEmpty()) return out
                }
            } catch (ignored: Exception) {}
        }
        val cw = MediaWatchService.Store.listForPackage(host, pkg, MAX_SHELF_ITEMS)
        val appName = host.appLabel(pkg)
        for (it in cw) {
            if (out.size >= MAX_SHELF_ITEMS) break
            val c = WatchCardData()
            c.key = it!!.key
            c.pkg = pkg
            c.appName = appName
            c.title = it.title
            if (
                it.remainingMin > 0 &&
                    it.overview != null &&
                    !it.overview!!.isEmpty() &&
                    it.overview != it.title
            ) {
                c.subtitle =
                    it.overview +
                        " · " +
                        it.remainingMin.toString() +
                        I18n.resourceString(host, R.string.text_min_left)
            } else if (it.remainingMin > 0) {
                c.subtitle =
                    it.remainingMin.toString() + I18n.resourceString(host, R.string.text_min_left)
            } else if (it.overview != null && !it.overview!!.isEmpty()) {
                c.subtitle = it.overview
            } else {
                c.subtitle = I18n.resourceString(host, R.string.text_resume_playback)
            }
            c.progress = if (it.progress > 0) it.progress else 0.08f
            c.backdropUrl = it.backdrop
            c.sourceItem = it
            c.removable = true
            if (it.backdrop != null && !it.backdrop!!.isEmpty()) {
                c.thumb = shelfThumbs.get(it.backdrop)
            }
            out.add(c)
        }
        return out
    }

    private fun populateWatchRow(
        pkg: String?,
        cards: List<WatchCardData?>?,
        forcedFocusSlot: Int = -1,
    ) {
        if (
            (cards == null ||
                cards.isEmpty() ||
                !host.cwEnabled() ||
                moreExpanded ||
                moveDockIdx >= 0 ||
                pkg == null ||
                pkg != activeShelfPkg)
        ) {
            val wasFocusedInShelf = shelfCards.contains(host.getCurrentFocus())
            animateShelfOut()
            if (wasFocusedInShelf) {
                focusDock(focusedDockIdx)
            }
            if (
                !moreExpanded &&
                    moveDockIdx < 0 &&
                    !isAnyPopupShowing &&
                    HomeDashboard.isShowWhenNoCw(host)
            ) {
                showDashboard()
            }
            return
        }
        hideDashboard()
        val wasVisible = shelfBox!!.getVisibility() == View.VISIBLE && !shelfHiding
        val sb = StringBuilder(pkg).append("::")
        run({
            var i = 0
            while (i < cards.size && i < MAX_SHELF_ITEMS) {
                val c = cards.get(i)
                sb.append(c!!.key)
                    .append('|')
                    .append(c.title)
                    .append('|')
                    .append(c.subtitle)
                    .append('|')
                    .append(c.progress)
                    .append(';')
                i++
            }
        })
        val sig = sb.toString()
        if (sig == lastWatchSig && !shelfCards.isEmpty() && wasVisible) {
            if (forcedFocusSlot >= 0) {
                shelfCards.get(Math.min(forcedFocusSlot, shelfCards.size - 1))!!.requestFocus()
            }
            return
        }
        val currentSlot = shelfCards.indexOf(host.getCurrentFocus())
        val focusedSlot = if (forcedFocusSlot >= 0) forcedFocusSlot else currentSlot
        lastWatchSig = sig
        if (dockBox != null) dockBox!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
        shelfRow!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
        shelfRow!!.removeAllViews()
        shelfCards.clear()
        if (shelfScroll != null) shelfScroll!!.scrollTo(0, 0)
        val cardW = dp(SHELF_CARD_W_DP)
        val cardH = dp(SHELF_CARD_H_DP)
        val gap = dp(SHELF_CARD_GAP_DP)
        var i = 0
        while (i < cards.size && i < MAX_SHELF_ITEMS) {
            val idx = i
            val data = cards.get(i)
            val card = buildWatchCard(data, idx, cardW, cardH)
            val lp = LinearLayout.LayoutParams(cardW, cardH)
            if (i > 0) lp.leftMargin = gap
            shelfRow!!.addView(card, lp)
            shelfCards.add(card)
            i++
        }
        val wasHiding = shelfHiding
        shelfHiding = false
        shelfBox!!.animate()!!.cancel()
        shelfBox!!.setVisibility(View.VISIBLE)
        if (wasVisible || isAnyPopupShowing || cwAnimSuppressed()) {
            // Switching between apps that both have a continue-watching row: no re-animation.
            shelfBox!!.setAlpha(1f)
            shelfBox!!.setTranslationY(0f)
        } else {
            if (!wasHiding) {
                shelfBox!!.setAlpha(0f)
                shelfBox!!.setTranslationY(dp(10f).toFloat())
            }
            shelfBox!!
                .animate()!!
                .alpha(1f)
                .translationY(0f)
                .setDuration(180)
                .setInterpolator(MainActivity.LIFT)
                .withEndAction(null)
                .start()
        }
        shelfRow!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
        if (focusedSlot >= 0 && !shelfCards.isEmpty()) {
            shelfCards.get(Math.min(focusedSlot, shelfCards.size - 1))!!.requestFocus()
        }
        if (dockBox != null) dockBox!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
    }

    @JvmOverloads
    fun buildWatchCard(
        d: WatchCardData?,
        index: Int,
        cardW: Int,
        cardH: Int,
        onFocus: View.OnFocusChangeListener? =
            View.OnFocusChangeListener { v, has ->
                if (has) {
                    focusedShelfIdx = index
                } else {
                    overlay!!.post(Runnable({ this.hideShelfIfFocusLeft() }))
                }
            },
    ): View {
        val card = watchCard(d, cardW, cardH, onFocus)
        card.setLongClickable(true)
        card.setOnClickListener({ v -> openWatchCard(d!!) })
        card.setOnLongClickListener({ v ->
            showWatchCardMenu(v, d!!)
            true
        })
        if (d!!.thumb == null && d.backdropUrl != null && !d.backdropUrl!!.isEmpty()) {
            val url = d.backdropUrl
            host.io.execute({
                var b = shelfThumbs.get(url)
                if (b == null) {
                    b = Suggestions.image(host, url, "w300", 240)
                    if (b != null) shelfThumbs.put(url, b)
                }
                if (b != null) {
                    val bmp = b
                    host.handler.post({
                        d.thumb = bmp
                        card.artwork = bmp
                    })
                }
            })
        }
        return card
    }

    internal fun watchCard(
        d: WatchCardData?,
        cardW: Int,
        cardH: Int,
        onFocus: View.OnFocusChangeListener?,
    ): WatchTile {
        val card = WatchTile(host, d!!, getSquareAppLogo(d.pkg))
        val r = dp(15f).toFloat()
        val glass =
            MainActivity.LiquidGlass(
                r,
                0x5C1E141C,
                host.glassSource,
                host.screenW,
                host.screenH,
                host.unit,
            )
        glass.lens = dp(6f).toFloat()
        glass.rimStrength = 0.42f
        card.setBackground(glass)

        card.setOnFocusChangeListener({ v, has ->
            v!!
                .animate()!!
                .scaleX(if (has) 1.035f else 1f)
                .scaleY(if (has) 1.035f else 1f)
                .translationY((if (has) -dp(2f) else 0).toFloat())
                .setDuration(180)
                .setInterpolator(MainActivity.LIFT)
                .start()
            if (onFocus != null) onFocus.onFocusChange(v, has)
        })
        return card
    }

    /**
     * Placeholder version of [.watchCard]: same glass card and layout, with soft blocks where the
     * thumbnail, app name, title, subtitle and progress bar go. The blocks pulse gently; `index`
     * staggers the pulse so a row of them ripples. Not focusable.
     */
    fun ghostWatchCard(index: Int): View {
        val card = LinearLayout(host)
        card.setOrientation(LinearLayout.HORIZONTAL)
        card.setGravity(Gravity.CENTER_VERTICAL)
        val pad = dp(8f)
        card.setPadding(pad, pad, dp(12f), pad)
        val glass =
            MainActivity.LiquidGlass(
                dp(15f).toFloat(),
                0x5C1E141C,
                host.glassSource,
                host.screenW,
                host.screenH,
                host.unit,
            )
        glass.lens = dp(6f).toFloat()
        glass.rimStrength = 0.42f
        card.setBackground(glass)

        val thumb = ghostBlock(dp(8.5f).toFloat())
        card.addView(thumb, LinearLayout.LayoutParams(dp(84f), dp(48f)))

        val body = LinearLayout(host)
        body.setOrientation(LinearLayout.VERTICAL)
        body.setGravity(Gravity.CENTER_VERTICAL)
        val blp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        blp.leftMargin = dp(10f)
        card.addView(body, blp)

        // App name, title, subtitle: widths vary a little per card so the row doesn't look stamped.
        val lines =
            arrayOf<FloatArray?>(
                floatArrayOf(44f, 7f, 0f),
                floatArrayOf((if (index % 2 == 0) 132 else 108).toFloat(), 11f, 5f),
                floatArrayOf((if (index % 2 == 0) 78 else 92).toFloat(), 8f, 5f),
            )
        for (l in lines) {
            val b = ghostBlock(dp(3.5f).toFloat())
            val lp = LinearLayout.LayoutParams(dp(l!![0]), dp(l[1]))
            lp.topMargin = dp(l[2])
            body.addView(b, lp)
        }
        val bar = ghostBlock(dp(1.5f).toFloat())
        val plp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2.5f))
        plp.topMargin = dp(7f)
        body.addView(bar, plp)

        val pulse = ValueAnimator.ofFloat(0.45f, 1f)
        pulse!!.setDuration(850)
        pulse.setStartDelay(index * 140L)
        pulse.setRepeatMode(ValueAnimator.REVERSE)
        pulse.setRepeatCount(ValueAnimator.INFINITE)
        pulse.addUpdateListener({ a ->
            val alpha = a.getAnimatedValue() as Float
            thumb.setAlpha(alpha)
            body.setAlpha(alpha)
        })
        card.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                public override fun onViewAttachedToWindow(v: View) {
                    if (!pulse.isStarted()) pulse.start()
                }

                public override fun onViewDetachedFromWindow(v: View) {
                    pulse.cancel()
                }
            }
        )
        return card
    }

    private fun ghostBlock(radius: Float): View {
        val v = View(host)
        val bg = GradientDrawable()
        bg.setCornerRadius(radius)
        bg.setColor(0x2EFFFFFF)
        v.setBackground(bg)
        return v
    }

    /**
     * Fades the Keep Watching row out while a continue-watching popup sits in front of it. Checks
     * all popups, so moving from one app's tile straight to another's keeps it hidden.
     */
    fun updateShelfDim() {
        var dim = false
        for (p in watchPopups) dim = dim or p!!.isShowing
        val a = if (dim) 0f else 1f
        if (shelfHeader != null) {
            shelfHeader!!.animate()!!.cancel()
            shelfHeader!!.setAlpha(a)
        }
        if (shelfRow != null) {
            shelfRow!!.animate()!!.cancel()
            shelfRow!!.setAlpha(a)
        }
    }

    private fun openWatchCard(d: WatchCardData) {
        if (d.sourceItem != null) {
            host.openHeroItem(d.sourceItem!!)
            return
        }
        if (d.pkg != null && !d.pkg!!.isEmpty()) {
            for (e in host.all.values) {
                if (d.pkg == e!!.pkg && e.launch != null) {
                    host.launchAnimated(null, e)
                    return
                }
            }
            var launch = host.getPackageManager().getLeanbackLaunchIntentForPackage(d.pkg!!)
            if (launch == null) launch = host.getPackageManager().getLaunchIntentForPackage(d.pkg!!)
            if (launch != null) {
                host.showLaunchDim()
                if (Suggestions.start(host, launch)) {
                    host.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                    val pkg = d.pkg
                    host.io.execute({ host.noteLaunched(pkg) })
                } else {
                    host.clearLaunchDim()
                }
                return
            }
        }
        // Fallback: open first streaming app or show toast
        if (!host.apps.isEmpty()) {
            host.launchAnimated(
                shelfCards.get(Math.min(focusedShelfIdx, shelfCards.size - 1)),
                host.apps.get(0)!!,
            )
        }
    }

    fun showWatchCardMenu(anchor: View?, d: WatchCardData) {
        val anchorIdx = Math.max(0, shelfCards.indexOf(anchor))
        val classicIdx = Math.max(0, host.classicCwCards.indexOf(anchor))
        val labels = ArrayList<String?>()
        val actions = ArrayList<Runnable?>()
        labels.add(I18n.resourceString(host, R.string.text_resume_45e750))
        actions.add({ openWatchCard(d) })
        var destructive = -1
        if (d.removable && d.key != null) {
            destructive = labels.size
            labels.add(I18n.resourceString(host, R.string.text_remove_from_keep_watching))
            actions.add({
                MediaWatchService.Store.remove(host, d.key, d.pkg, d.title)
                lastWatchSig = ""
                if (d.pkg != null) {
                    val cached = pkgWatchCache.get(d.pkg)
                    if (cached != null) {
                        val updated = ArrayList<WatchCardData?>()
                        for (item in cached) {
                            if (item == d) continue
                            if (d.key == item!!.key) continue
                            if (d.title != null && d.title == item.title) continue
                            updated.add(item)
                        }
                        pkgWatchCache.put(d.pkg!!, updated)
                        if (Scenes.isScenesLook(host)) {
                            if (activeShelfPkg == null) activeShelfPkg = d.pkg
                            if (d.pkg == activeShelfPkg) {
                                populateWatchRow(d.pkg, updated, anchorIdx)
                            }
                        }
                    } else {
                        pkgWatchCache.remove(d.pkg)
                    }
                }
                if (!Scenes.isScenesLook(host)) {
                    host.refreshClassicCwAfterRemove(d.pkg, classicIdx)
                } else {
                    refreshKeepWatching()
                }
            })
        }
        host.showMenu(anchor, d.title, labels, actions, destructive)
    }

    // ---------------------------------------------------------------- Bottom Frosted Glass Dock

    private fun buildBottomDock() {
        dockContainer = LinearLayout(host)
        dockContainer!!.setOrientation(LinearLayout.VERTICAL)
        dockContainer!!.setGravity(Gravity.CENTER_HORIZONTAL)
        dockContainer!!.setClipChildren(false)
        dockContainer!!.setClipToPadding(false)
        dockContainer!!.setElevation(0f)
        dockContainer!!.setOutlineProvider(null)
        dockContainer!!.setTranslationZ(dp(24f).toFloat())

        val ptrH = dp(5f)
        dockLabel = DockHint(host)
        dockLabel!!.setElevation(0f)
        dockLabel!!.setOutlineProvider(null)
        dockLabel!!.setTranslationZ(dp(32f).toFloat())
        dockLabel!!.setVisibility(View.INVISIBLE)
        val llp = LinearLayout.LayoutParams(dp(340f), dp(26f) + ptrH)
        llp.bottomMargin = dp(5f)
        dockContainer!!.addView(dockLabel, llp)

        dockBox = LinearLayout(host)
        dockBox!!.setOrientation(LinearLayout.VERTICAL)
        dockBox!!.setGravity(Gravity.CENTER_HORIZONTAL)
        dockBox!!.setClipChildren(false)
        dockBox!!.setClipToPadding(false)
        val padH = dp(13f)
        val padV = dp(10f)
        dockBox!!.setPadding(padH, padV, padH, padV)

        val dockGlass =
            MainActivity.LiquidGlass(
                dp(23f).toFloat(),
                0x541E141C,
                host.glassSource,
                host.screenW,
                host.screenH,
                host.unit,
            )
        dockGlass.lens = dp(10f).toFloat()
        dockGlass.rimStrength = 0.38f
        dockBox!!.setBackground(dockGlass)

        dockContainer!!.addView(
            dockBox,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val dlp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            )
        dlp.bottomMargin = dp(14f)
        overlay!!.addView(dockContainer, dlp)
    }

    private fun updateDockTooltip(tile: View?, text: String?) {
        if (dockLabel == null) return
        if (text == null || text.isEmpty() || tile == null || !Scenes.isDockNamesShown(host)) {
            dockLabel!!.setVisibility(View.INVISIBLE)
            return
        }
        dockLabel!!.caption = text
        val lblZ = dp(40f).toFloat()
        if (dockLabel!!.getTranslationZ() != lblZ) dockLabel!!.setTranslationZ(lblZ)
        if (dockBox != null && dockBox!!.getTranslationZ() != 0f) dockBox!!.setTranslationZ(0f)
        if (dockContainer != null) {
            val contZ = dp(24f).toFloat()
            if (dockContainer!!.getTranslationZ() != contZ) dockContainer!!.setTranslationZ(contZ)
        }
        if (dockLabel!!.getVisibility() != View.VISIBLE) {
            dockLabel!!.setVisibility(View.VISIBLE)
        }
        val align = Runnable {
            if (dockBox == null || dockBox!!.getWidth() <= 0 || tile.getWidth() <= 0)
                return@Runnable
            val parent = if ((tile.getParent() is View)) tile.getParent() as View? else null
            val rowLeft = if (parent != null) parent.getLeft() else 0
            val tileCenterInDock =
                rowLeft.toFloat() + tile.getLeft().toFloat() + tile.getWidth() / 2f
            val dockCenter = dockBox!!.getWidth() / 2f
            dockLabel!!.setTranslationX(tileCenterInDock - dockCenter)

            val idx = dockTiles.indexOf(tile)
            val visualRow =
                if ((idx >= 0 && idx < dockTileRowOf.size)) dockTileRowOf.get(idx) else 0
            if (visualRow <= 0 || parent == null) {
                // Row 1: sit cleanly right above the top of the dock
                dockLabel!!.setTranslationY(0f)
            } else {
                // Row 2 / Row 3: float directly above the focused icon itself, always-on-top over
                // upper row icons
                val focusedTileTopInContainer =
                    (dockBox!!.getTop() + parent.getTop() + tile.getTop() -
                        tile.getHeight() * 0.065f)
                val targetBottom = focusedTileTopInContainer - dp(4f)
                dockLabel!!.setTranslationY(targetBottom - dockLabel!!.getBottom())
            }
            dockLabel!!.invalidate()
        }
        if (
            (dockBox != null &&
                dockBox!!.getWidth() > 0 &&
                tile.getWidth() > 0 &&
                !dockBox!!.isLayoutRequested() &&
                !tile.isLayoutRequested())
        ) {
            align.run()
        } else if (dockBox != null) {
            dockBox!!.post(align)
        } else {
            tile.post(align)
        }
    }

    fun rebuildDock() {
        if (dockBox == null) return
        val savedFocusIdx = focusedDockIdx
        stopDockWiggle()
        dockBox!!.removeAllViews()
        dockTiles.clear()
        dockEntries.clear()
        dockRowTileIndices.clear()
        dockTileRowOf.clear()
        dockVisualToBucketRow.clear()
        moreExpanded = false

        val scale = Scenes.getDockScaleFactor(host)
        val tileSize = Math.max(dp(26f), Math.round(dp(54f) * scale))
        val tileGap = Math.max(dp(4f), Math.round(dp(10f) * scale))
        val padH = Math.max(dp(8f), Math.round(dp(13f) * scale))
        val padV = Math.max(dp(6f), Math.round(dp(10f) * scale))
        dockBox!!.setPadding(padH, padV, padH, padV)

        val maxDockInnerW = Math.max(tileSize * 4, host.screenW - dp(72f) - 2 * padH)
        val maxColsFit = Math.max(4, (maxDockInnerW + tileGap) / (tileSize + tileGap))
        val cols = Math.min(12, maxColsFit)
        currentDockCols = cols
        val dockRows = Scenes.getDockRows(host)
        val totalSlots = cols * dockRows

        // Collect installed apps for Home and Other Apps
        val homePool = ArrayList<MainActivity.AppEntry?>()
        val seenPkgs = HashSet<String?>()
        for (e in host.apps) {
            if (MainActivity.SETTINGS_KEY == e!!.key || MainActivity.TV_SETTINGS == e.pkg) {
                continue // Settings has its own dedicated Gear tile in the dock
            }
            homePool.add(e)
            if (e.pkg != null) seenPkgs.add(e.pkg)
        }

        val otherPool = ArrayList<MainActivity.AppEntry?>()
        for (o in host.otherApps) {
            if (MainActivity.SETTINGS_KEY == o!!.key || MainActivity.TV_SETTINGS == o.pkg) {
                continue
            }
            if (o.pkg == null || !seenPkgs.contains(o.pkg)) {
                otherPool.add(o)
                if (o.pkg != null) seenPkgs.add(o.pkg)
            }
        }

        // Determine if Other Apps (...) button is needed:
        // Hidden when otherPool is empty AND all homePool apps + Gear fit in totalSlots.
        val hasAnyOtherOrOverflow = !otherPool.isEmpty() || (homePool.size + 1 > totalSlots)

        val maxDockApps =
            if (hasAnyOtherOrOverflow) Math.max(1, totalSlots - 2) else Math.max(1, totalSlots - 1)
        currentMaxSingleRowApps = maxDockApps

        val visibleApps = homePool.subList(0, Math.min(maxDockApps, homePool.size))

        val gearEntry = MainActivity.AppEntry()
        gearEntry.key = GEAR_KEY
        gearEntry.label = I18n.resourceString(host, R.string.text_settings)

        var moreEntry: MainActivity.AppEntry? = null
        if (hasAnyOtherOrOverflow) {
            moreEntry = MainActivity.AppEntry()
            moreEntry.key = MORE_KEY
            moreEntry.label = I18n.resourceString(host, R.string.text_other_apps_5ccac2)
        }

        // Group apps into explicit dock rows (default row 0 overflows naturally into rows 1/2
        // identical to sequential layout, while apps explicitly moved to Row 2 / Row 3 appear
        // directly on their assigned row even when Row 1 isn't full).
        val buckets = ArrayList<MutableList<MainActivity.AppEntry?>?>(dockRows)
        for (r in 0 until dockRows) {
            buckets.add(ArrayList<MainActivity.AppEntry?>())
        }
        if (dockRows <= 1) {
            buckets.get(0)!!.addAll(visibleApps)
            buckets.get(0)!!.add(gearEntry)
            if (moreEntry != null) buckets.get(0)!!.add(moreEntry)
        } else {
            for (e in visibleApps) {
                val prefRow = Math.min(dockRows - 1, Scenes.getAppDockRow(host, e!!.key))
                var placed = -1
                if (buckets.get(prefRow)!!.size < cols) {
                    placed = prefRow
                } else {
                    for (step in 1 until dockRows) {
                        val cand = (prefRow + step) % dockRows
                        if (buckets.get(cand)!!.size < cols) {
                            placed = cand
                            break
                        }
                    }
                }
                if (placed >= 0) {
                    buckets.get(placed)!!.add(e)
                }
            }
            // Place Gear (and More) into the first row that fits them together, or spill
            // individually.
            val specialCount = if (moreEntry != null) 2 else 1
            var specialRow = -1
            for (r in 0 until dockRows) {
                if (buckets.get(r)!!.size + specialCount <= cols) {
                    specialRow = r
                    break
                }
            }
            if (specialRow >= 0) {
                buckets.get(specialRow)!!.add(gearEntry)
                if (moreEntry != null) buckets.get(specialRow)!!.add(moreEntry)
            } else {
                for (r in 0 until dockRows) {
                    if (buckets.get(r)!!.size < cols) {
                        buckets.get(r)!!.add(gearEntry)
                        break
                    }
                }
                if (moreEntry != null) {
                    for (r in 0 until dockRows) {
                        if (buckets.get(r)!!.size < cols) {
                            buckets.get(r)!!.add(moreEntry)
                            break
                        }
                    }
                }
            }
        }

        for (r in 0 until dockRows) {
            val bucket = buckets.get(r)
            if (bucket!!.isEmpty()) continue
            val visualRowIdx = dockRowTileIndices.size
            val rowTileList = ArrayList<Int>(bucket.size)
            dockRowTileIndices.add(rowTileList)
            dockVisualToBucketRow.add(r)

            val row = LinearLayout(host)
            row.setOrientation(LinearLayout.HORIZONTAL)
            row.setGravity(Gravity.CENTER_VERTICAL)
            row.setClipChildren(false)
            row.setClipToPadding(false)
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            if (visualRowIdx > 0) rlp.topMargin = tileGap
            dockBox!!.addView(row, rlp)

            for (c in bucket.indices) {
                val entry = bucket.get(c)
                val flatIdx = dockEntries.size
                dockEntries.add(entry)
                val tile = buildDockTile(entry, flatIdx, tileSize, scale)
                val tlp = LinearLayout.LayoutParams(tileSize, tileSize)
                if (c > 0) tlp.leftMargin = tileGap
                row.addView(tile, tlp)
                dockTiles.add(tile)
                rowTileList.add(flatIdx)
                dockTileRowOf.add(visualRowIdx)
            }
        }
        updateShelfAndDashboardTopMargin()
        focusedDockIdx = Math.max(0, Math.min(savedFocusIdx, Math.max(0, dockTiles.size - 1)))
        dockBox!!.requestLayout()
        dockBox!!.invalidate()
        if (dockContainer != null) {
            dockContainer!!.requestLayout()
            dockContainer!!.invalidate()
        }
    }

    private fun buildDockTile(
        a: MainActivity.AppEntry?,
        index: Int,
        size: Int,
        scale: Float,
    ): View {
        val rad = Math.max(dp(6f), Math.round(dp(13f) * scale)).toFloat()
        val tile = HomeTiles.tile(host, a!!, true, rad)
        val isGear = GEAR_KEY == a.key
        val isMore = MORE_KEY == a.key
        tile.setOnFocusChangeListener({ v, has ->
            val popup = if (isGear || isMore) null else watchPopupFor(a.pkg)
            if (has) {
                scheduleDockFocusSync(v, a, isGear, isMore, popup)
            } else {
                if (popup != null) popup.onTileFocus(v, a.pkg, false)
                onDockTileFocusForShelf(v, a, isGear, isMore, popup, false)
            }
            v!!.setPivotX(if (v.getWidth() > 0) v.getWidth() / 2f else size / 2f)
            v.setPivotY(if (v.getHeight() > 0) v.getHeight() / 2f else size / 2f)
            if (has) {
                focusedDockIdx = index
                if (moveDockIdx >= 0) {
                    val multiRow = Scenes.getDockRows(host) > 1
                    val label = (a.label).toString()
                    if (multiRow) {
                        updateDockTooltip(
                            v,
                            I18n.resourceString(host, R.string.scene_move_dock_arrows, label),
                        )
                    } else {
                        updateDockTooltip(
                            v,
                            I18n.resourceString(
                                host,
                                if (label.isEmpty()) R.string.dock_move_tooltip_empty
                                else R.string.dock_move_tooltip,
                                label,
                            ),
                        )
                    }
                } else {
                    updateDockTooltip(v, a.label)
                }
                v.animate()!!.cancel()
                v.animate()!!
                    .scaleX(1.13f)
                    .scaleY(1.13f)
                    .translationY(0f)
                    .setDuration(190)
                    .setInterpolator(MainActivity.LIFT)
                    .start()
            } else {
                v.animate()!!.cancel()
                v.animate()!!
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(150)
                    .setInterpolator(MainActivity.EASE)
                    .start()
                overlay!!.post({ if (!isAnyDockTileFocused) updateDockTooltip(null, "") })
            }
        })

        tile.setOnClickListener({ v ->
            if (moveDockIdx >= 0) {
                endDockMove()
                return@setOnClickListener
            }
            if (isGear) {
                showGearSheet(v)
            } else if (isMore) {
                showOtherAppsSheet(v)
            } else {
                openDockApp(v, a)
            }
        })

        tile.setOnLongClickListener({ v ->
            if (!isGear && !isMore && moveDockIdx < 0) {
                showDockAppMenu(index, a, v)
                return@setOnLongClickListener true
            }
            false
        })

        return tile
    }

    fun openDockApp(tile: View?, a: MainActivity.AppEntry) {
        if (a.key != null && a.key!!.startsWith("demo_app:")) {
            for (e in host.all.values) {
                if (a.pkg != null && a.pkg == e!!.pkg && e.launch != null) {
                    host.launchAnimated(tile, e)
                    return
                }
            }
            var launch = host.getPackageManager().getLeanbackLaunchIntentForPackage(a.pkg!!)
            if (launch == null) launch = host.getPackageManager().getLaunchIntentForPackage(a.pkg!!)
            if (launch != null) {
                host.showLaunchDim()
                if (Suggestions.start(host, launch)) {
                    host.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                    val pkg = a.pkg
                    host.io.execute({ host.noteLaunched(pkg) })
                } else {
                    host.clearLaunchDim()
                }
                return
            }
            // Try opening Play Store or Settings if not installed on this device
            if (!Suggestions.start(host, a.launch!!)) {
                host.toast(I18n.resourceString(host, R.string.message_app_not_installed, a.label))
            }
            return
        }
        host.launchAnimated(tile, a)
    }

    private fun toggleMoreApps() {
        val returnTile =
            if ((focusedDockIdx >= 0 && focusedDockIdx < dockTiles.size))
                dockTiles.get(focusedDockIdx)
            else null
        showOtherAppsSheet(returnTile)
    }

    private fun moveVisibleDockAppToOtherApps(targetApp: MainActivity.AppEntry?) {
        if (targetApp == null) return
        // Collect any implicit overflow apps in homePool beyond the currently visible dock apps
        // so moving 1 visible dock app to Other Apps immediately reduces the dock length by 1 icon!
        val homePool = ArrayList<MainActivity.AppEntry?>()
        for (e in host.apps) {
            if (MainActivity.SETTINGS_KEY == e!!.key || MainActivity.TV_SETTINGS == e.pkg) {
                continue
            }
            homePool.add(e)
        }
        val visibleCount = Math.min(currentMaxSingleRowApps, homePool.size)
        if (homePool.size > visibleCount) {
            val overflowToMove =
                ArrayList<MainActivity.AppEntry?>(homePool.subList(visibleCount, homePool.size))
            for (ov in overflowToMove) {
                if (ov !== targetApp) {
                    host.setOtherApp(ov, true)
                }
            }
        }
        Scenes.setAppDockRow(host, targetApp.key, 0)
        host.setOtherApp(targetApp, true)
    }

    private fun showAppOnHomeDock(targetApp: MainActivity.AppEntry?): Boolean {
        if (targetApp == null) return false

        val scale = Scenes.getDockScaleFactor(host)
        val tileSize = Math.max(dp(26f), Math.round(dp(54f) * scale))
        val tileGap = Math.max(dp(4f), Math.round(dp(10f) * scale))
        val padH = Math.max(dp(8f), Math.round(dp(13f) * scale))
        val maxDockInnerW = Math.max(tileSize * 4, host.screenW - dp(72f) - 2 * padH)
        val maxColsFit = Math.max(4, (maxDockInnerW + tileGap) / (tileSize + tileGap))
        val cols = Math.min(12, maxColsFit)
        val dockRows = Scenes.getDockRows(host)
        val totalSlots = cols * dockRows

        val homePool = ArrayList<MainActivity.AppEntry?>()
        val seenPkgs = HashSet<String?>()
        for (e in host.apps) {
            if (MainActivity.SETTINGS_KEY == e!!.key || MainActivity.TV_SETTINGS == e.pkg) {
                continue
            }
            homePool.add(e)
            if (e.pkg != null) seenPkgs.add(e.pkg)
        }

        var otherRemaining = 0
        for (o in host.otherApps) {
            if (o === targetApp) continue
            if (MainActivity.SETTINGS_KEY == o!!.key || MainActivity.TV_SETTINGS == o.pkg) continue
            if (o.pkg == null || !seenPkgs.contains(o.pkg)) {
                otherRemaining++
            }
        }

        // If targetApp is already in homePool beyond visible slots, check if dock already has max
        // visible apps
        val alreadyInHome = homePool.contains(targetApp)
        val visibleSlotsIfOther = Math.max(1, totalSlots - 2)
        val visibleSlotsIfNoOther = Math.max(1, totalSlots - 1)
        val effectiveCountAfter = if (alreadyInHome) homePool.size else (homePool.size + 1)
        val willHaveOtherOrOverflow = otherRemaining > 0 || (effectiveCountAfter + 1 > totalSlots)
        val maxAllowed = if (willHaveOtherOrOverflow) visibleSlotsIfOther else visibleSlotsIfNoOther

        val currentlyVisible = Math.min(homePool.size, maxAllowed)
        if (alreadyInHome && homePool.indexOf(targetApp) < currentlyVisible) {
            return true
        }
        if (currentlyVisible >= maxAllowed) {
            host.toast(I18n.resourceString(host, R.string.scene_dock_full, maxAllowed))
            return false
        }

        // Normalize any stale overflow beyond maxAllowed to Other Apps so no hidden apps accumulate
        if (homePool.size > currentlyVisible) {
            val overflowToMove =
                ArrayList<MainActivity.AppEntry?>(homePool.subList(currentlyVisible, homePool.size))
            for (ov in overflowToMove) {
                if (ov !== targetApp) {
                    host.setOtherApp(ov, true)
                }
            }
        }

        host.setOtherApp(targetApp, false)
        val idx = host.apps.indexOf(targetApp)
        if (idx >= 0 && idx >= maxAllowed) {
            host.apps.removeAt(idx)
            val insertAt = Math.max(0, Math.min(maxAllowed - 1, host.apps.size))
            host.apps.add(insertAt, targetApp)
            host.saveOrder()
        }
        return true
    }

    /** macOS 26 style "Applications" (App Library) popup modal for Other Apps. */
    fun showOtherAppsSheet(returnTo: View?) {
        closeSheet()
        sheetReturnFocus = returnTo
        sheetLayer = FrameLayout(host)
        sheetLayer!!.setClickable(true)
        sheetLayer!!.setClipChildren(false)
        sheetLayer!!.setClipToPadding(false)
        host.addBlurredBackdrop(sheetLayer, 0x55000000)
        if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
            shelfBox!!.animate()!!.alpha(0f).setDuration(150).start()
        }
        if (dashboardBox != null && dashboardBox!!.getVisibility() == View.VISIBLE) {
            dashboardBox!!.animate()!!.alpha(0f).setDuration(150).start()
        }

        // Gather overflow apps from homePool + apps in otherApps
        val homePool = ArrayList<MainActivity.AppEntry?>()
        val seenPkgs = HashSet<String?>()
        for (e in host.apps) {
            if (MainActivity.SETTINGS_KEY == e!!.key || MainActivity.TV_SETTINGS == e.pkg) {
                continue
            }
            homePool.add(e)
            if (e.pkg != null) seenPkgs.add(e.pkg)
        }
        val popupApps = ArrayList<MainActivity.AppEntry?>()
        if (homePool.size > currentMaxSingleRowApps) {
            popupApps.addAll(homePool.subList(currentMaxSingleRowApps, homePool.size))
        }
        for (o in host.otherApps) {
            if (MainActivity.SETTINGS_KEY == o!!.key || MainActivity.TV_SETTINGS == o.pkg) {
                continue
            }
            if (o.pkg == null || !seenPkgs.contains(o.pkg)) {
                popupApps.add(o)
                if (o.pkg != null) seenPkgs.add(o.pkg)
            }
        }
        if (popupApps.isEmpty()) {
            popupApps.addAll(homePool)
        }

        HomeSheets.applications(this, popupApps.filterNotNull())
    }

    fun showOtherAppItemMenu(a: MainActivity.AppEntry?, anchor: View?) {
        val labels = ArrayList<String?>()
        val actions = ArrayList<Runnable?>()
        labels.add(I18n.resourceString(host, R.string.text_open_4f0000))
        actions.add({
            closeSheetImmediate()
            openDockApp(anchor, a!!)
        })

        val isOverflowHomeApp = host.apps.contains(a)
        if (isOverflowHomeApp && !host.isSettings(a!!)) {
            labels.add(I18n.resourceString(host, R.string.legacy_error_remove_from_dock_b27d77465c))
            actions.add({
                host.setOtherApp(a, true)
                rebuildDock()
                if (sheetLayer != null) {
                    val ret = sheetReturnFocus
                    closeSheetImmediate()
                    showOtherAppsSheet(ret)
                }
            })
        }

        labels.add(I18n.resourceString(host, R.string.text_show_on_home_screen))
        actions.add({
            if (showAppOnHomeDock(a)) {
                rebuildDock()
                if (sheetLayer != null) {
                    val ret = sheetReturnFocus
                    closeSheetImmediate()
                    showOtherAppsSheet(ret)
                }
            }
        })

        labels.add(I18n.resourceString(host, R.string.text_rename_f9a6a6))
        actions.add({
            host.promptRenameApp(
                a,
                {
                    rebuildDock()
                    if (sheetLayer != null) {
                        val ret = sheetReturnFocus
                        closeSheetImmediate()
                        showOtherAppsSheet(ret)
                    }
                },
            )
        })

        labels.add(I18n.resourceString(host, R.string.text_change_app_icon))
        actions.add({
            host.promptChangeAppIcon(
                a,
                {
                    invalidateAppLogoCache(a)
                    host.loadApps()
                    host.buildGrid()
                    rebuildDock()
                    if (sheetLayer != null) {
                        val ret = sheetReturnFocus
                        closeSheetImmediate()
                        showOtherAppsSheet(ret)
                    }
                },
            )
        })

        if (!host.isSettings(a!!)) {
            labels.add(I18n.resourceString(host, R.string.text_hide))
            actions.add({
                host.setHidden(a, true)
                rebuildDock()
                if (sheetLayer != null) {
                    val ret = sheetReturnFocus
                    closeSheetImmediate()
                    showOtherAppsSheet(ret)
                }
            })
        }

        if (a.pkg != null && !a.key!!.startsWith("demo_app:") && MainActivity.INPUTS_KEY != a.key) {
            labels.add(I18n.resourceString(host, R.string.text_app_info_c575c9))
            actions.add({
                closeSheetImmediate()
                host.startSafe(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.pkg!!),
                    )
                )
            })
            if (!a.system) {
                labels.add(I18n.resourceString(host, R.string.text_uninstall_3fd78c))
                actions.add({
                    closeSheetImmediate()
                    host.startSafe(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg!!)))
                })
            }
        }

        val uninstIdx = labels.indexOf(I18n.resourceString(host, R.string.text_uninstall_3fd78c))
        host.showMenu(anchor, a.label, labels, actions, uninstIdx)
    }

    private fun showDockAppMenu(index: Int, a: MainActivity.AppEntry?, tile: View?) {
        val labels = ArrayList<String?>()
        val actions = ArrayList<Runnable?>()
        labels.add(I18n.resourceString(host, R.string.text_open_4f0000))
        actions.add({ openDockApp(tile, a!!) })

        val realIdx = host.apps.indexOf(a)
        if (realIdx >= 0) {
            labels.add(I18n.resourceString(host, R.string.text_move))
            actions.add({ startDockMove(index) })
        }

        val dockRows = Scenes.getDockRows(host)
        if (dockRows > 1 && realIdx >= 0 && !host.otherApps.contains(a)) {
            val curVisualRow =
                if ((index >= 0 && index < dockTileRowOf.size)) dockTileRowOf.get(index) else 0
            val curBucketRow =
                if ((curVisualRow >= 0 && curVisualRow < dockVisualToBucketRow.size))
                    dockVisualToBucketRow.get(curVisualRow)
                else Math.min(dockRows - 1, Scenes.getAppDockRow(host, a!!.key))
            for (r in 0 until dockRows) {
                if (r == curBucketRow) continue
                val targetRow = r
                labels.add(I18n.resourceString(host, R.string.scene_move_to_row, r + 1))
                actions.add({ moveAppToDockRow(a, targetRow, false) })
            }
        }

        labels.add(I18n.resourceString(host, R.string.text_rename_f9a6a6))
        actions.add({
            host.promptRenameApp(
                a,
                {
                    rebuildDock()
                    val targetIdx = Math.min(index, Math.max(0, dockTiles.size - 1))
                    focusDock(targetIdx)
                    if (
                        targetIdx >= 0 && targetIdx < dockTiles.size && targetIdx < dockEntries.size
                    ) {
                        updateDockTooltip(
                            dockTiles.get(targetIdx),
                            dockEntries.get(targetIdx)!!.label,
                        )
                    }
                },
            )
        })

        labels.add(I18n.resourceString(host, R.string.text_change_app_icon))
        actions.add({
            host.promptChangeAppIcon(
                a,
                {
                    invalidateAppLogoCache(a)
                    host.loadApps()
                    host.buildGrid()
                    rebuildDock()
                    val targetIdx = Math.min(index, Math.max(0, dockTiles.size - 1))
                    focusDock(targetIdx)
                },
            )
        })

        val inOtherApps = host.otherApps.contains(a)
        if (!host.isSettings(a!!)) {
            if (inOtherApps) {
                labels.add(I18n.resourceString(host, R.string.text_show_on_home_screen))
                actions.add({
                    showAppOnHomeDock(a)
                    rebuildDock()
                    focusDock(Math.min(index, Math.max(0, dockTiles.size - 1)))
                })
            } else {
                labels.add(I18n.resourceString(host, R.string.text_move_to_other_apps))
                actions.add({
                    moveVisibleDockAppToOtherApps(a)
                    rebuildDock()
                    focusDock(Math.min(index, Math.max(0, dockTiles.size - 1)))
                })
            }
            labels.add(I18n.resourceString(host, R.string.text_hide))
            actions.add({
                host.setHidden(a, true)
                rebuildDock()
                focusDock(Math.min(index, Math.max(0, dockTiles.size - 1)))
            })
        }

        if (a.pkg != null && !a.key!!.startsWith("demo_app:") && MainActivity.INPUTS_KEY != a.key) {
            labels.add(I18n.resourceString(host, R.string.text_app_info_c575c9))
            actions.add({
                host.startSafe(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.pkg!!),
                    )
                )
            })
            if (!a.system) {
                labels.add(I18n.resourceString(host, R.string.text_uninstall_3fd78c))
                actions.add({
                    host.startSafe(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg!!)))
                })
            }
        }

        labels.add(I18n.resourceString(host, R.string.text_reset_layout))
        actions.add({
            host.prefs!!
                .edit()!!
                .remove(MainActivity.PREF_ORDER)!!
                .remove(MainActivity.PREF_OTHER)!!
                .apply()
            Scenes.clearAllAppDockRows(host)
            host.loadApps()
            rebuildDock()
            focusDock(0)
        })

        val uninstIdx = labels.indexOf(I18n.resourceString(host, R.string.text_uninstall_3fd78c))
        host.showMenu(tile, a.label, labels, actions, uninstIdx)
    }

    private fun findDockEntryIndex(a: MainActivity.AppEntry?): Int {
        if (a == null) return -1
        for (i in dockEntries.indices) {
            val e = dockEntries.get(i)
            if (e === a || (a.key != null && a.key == e!!.key)) {
                return i
            }
        }
        return -1
    }

    private fun moveAppToDockRow(
        a: MainActivity.AppEntry?,
        targetBucketRow: Int,
        keepMoveMode: Boolean,
    ) {
        if (a == null || a.key == null) return
        val dockRows = Scenes.getDockRows(host)
        if (dockRows <= 1) return
        val target = Math.max(0, Math.min(dockRows - 1, targetBucketRow))
        val cols = Math.max(1, currentDockCols)

        val oldIdx = findDockEntryIndex(a)
        val oldVisualRow =
            if ((oldIdx >= 0 && oldIdx < dockTileRowOf.size)) dockTileRowOf.get(oldIdx) else 0
        val oldBucketRow =
            if ((oldVisualRow >= 0 && oldVisualRow < dockVisualToBucketRow.size))
                dockVisualToBucketRow.get(oldVisualRow)
            else Math.min(dockRows - 1, Scenes.getAppDockRow(host, a.key))
        if (oldBucketRow == target) return

        // If target row is already at full capacity (cols apps), swap its last non-special app into
        // oldBucketRow.
        val targetVisualRow = dockVisualToBucketRow.indexOf(target)
        if (targetVisualRow >= 0 && targetVisualRow < dockRowTileIndices.size) {
            val targetTiles = dockRowTileIndices.get(targetVisualRow)
            var targetAppCount = 0
            var lastAppInTarget: MainActivity.AppEntry? = null
            for (ti in targetTiles!!) {
                if (ti >= 0 && ti < dockEntries.size) {
                    val te = dockEntries.get(ti)
                    if (GEAR_KEY != te!!.key && MORE_KEY != te.key) {
                        targetAppCount++
                        lastAppInTarget = te
                    }
                }
            }
            if (targetAppCount >= cols && lastAppInTarget != null && lastAppInTarget !== a) {
                Scenes.setAppDockRow(host, lastAppInTarget.key, oldBucketRow)
            }
        }

        Scenes.setAppDockRow(host, a.key, target)
        rebuildDock()
        var newIdx = findDockEntryIndex(a)
        if (newIdx < 0) newIdx = Math.max(0, Math.min(focusedDockIdx, dockTiles.size - 1))
        if (keepMoveMode) {
            moveDockIdx = newIdx
            focusDock(newIdx)
            if (newIdx >= 0 && newIdx < dockTiles.size) {
                startDockWiggle(dockTiles.get(newIdx))
            }
        } else {
            focusDock(newIdx)
        }
    }

    private fun startDockMove(index: Int) {
        moveDockIdx = index
        hideShelf()
        hideDashboard()
        focusDock(index)
        if (index >= 0 && index < dockTiles.size) {
            startDockWiggle(dockTiles.get(index))
        }
    }

    private fun moveDockBy(delta: Int) {
        if (moveDockIdx < 0 || moveDockIdx >= dockEntries.size) return
        val cur = dockEntries.get(moveDockIdx)
        val fromReal = host.apps.indexOf(cur)
        if (fromReal < 0) return

        // When multiple dock rows exist, swap with the visual left/right neighbor on the same row
        // so moving an icon left/right always shifts it visibly by 1 slot in its row.
        val visualRow =
            if ((moveDockIdx < dockTileRowOf.size)) dockTileRowOf.get(moveDockIdx) else 0
        if (visualRow >= 0 && visualRow < dockRowTileIndices.size && Math.abs(delta) == 1) {
            val rowIndices = dockRowTileIndices.get(visualRow)
            val posInRow = rowIndices!!.indexOf(moveDockIdx)
            val neighborPos = posInRow + delta
            if (posInRow >= 0 && neighborPos >= 0 && neighborPos < rowIndices.size) {
                val neighborDockIdx = rowIndices.get(neighborPos)
                if (neighborDockIdx >= 0 && neighborDockIdx < dockEntries.size) {
                    val neighbor = dockEntries.get(neighborDockIdx)
                    if (GEAR_KEY != neighbor!!.key && MORE_KEY != neighbor.key) {
                        val toReal = host.apps.indexOf(neighbor)
                        if (toReal >= 0) {
                            host.apps.set(fromReal, neighbor)
                            host.apps.set(toReal, cur)
                            host.saveOrder()
                            rebuildDock()
                            val newIdx = findDockEntryIndex(cur)
                            if (newIdx >= 0) moveDockIdx = newIdx
                            focusDock(moveDockIdx)
                            if (moveDockIdx >= 0 && moveDockIdx < dockTiles.size) {
                                startDockWiggle(dockTiles.get(moveDockIdx))
                            }
                            return
                        }
                    }
                }
            }
            return
        }

        val toReal = fromReal + delta
        if (toReal < 0 || toReal >= host.apps.size) return
        host.apps.removeAt(fromReal)
        host.apps.add(toReal, cur)
        host.saveOrder()
        rebuildDock()
        val newIdx = findDockEntryIndex(cur)
        if (newIdx >= 0) moveDockIdx = newIdx
        focusDock(moveDockIdx)
        if (moveDockIdx >= 0 && moveDockIdx < dockTiles.size) {
            startDockWiggle(dockTiles.get(moveDockIdx))
        }
    }

    private fun moveDockVertical(dir: Int) {
        if (moveDockIdx < 0 || moveDockIdx >= dockEntries.size) return
        val dockRows = Scenes.getDockRows(host)
        if (dockRows <= 1) return
        val cur = dockEntries.get(moveDockIdx)
        if (GEAR_KEY == cur!!.key || MORE_KEY == cur.key) return
        val visualRow =
            if ((moveDockIdx < dockTileRowOf.size)) dockTileRowOf.get(moveDockIdx) else 0
        val curBucketRow =
            if ((visualRow >= 0 && visualRow < dockVisualToBucketRow.size))
                dockVisualToBucketRow.get(visualRow)
            else Math.min(dockRows - 1, Scenes.getAppDockRow(host, cur.key))
        val targetBucket = curBucketRow + dir
        if (targetBucket < 0 || targetBucket >= dockRows) return
        moveAppToDockRow(cur, targetBucket, true)
    }

    private fun getTileCenterXInDock(tile: View?): Float {
        if (tile == null) return 0f
        val parent = if ((tile.getParent() is View)) tile.getParent() as View? else null
        val rowLeft = if (parent != null) parent.getLeft() else 0
        return rowLeft.toFloat() + tile.getLeft().toFloat() + tile.getWidth() / 2f
    }

    /**
     * Finds the dock tile index in `targetVisualRow` visually closest horizontally to `fromIdx`.
     * Fixes diagonal jumps when rows are centered with different icon counts.
     */
    private fun findNearestDockTileInRow(targetVisualRow: Int, fromIdx: Int): Int {
        if (targetVisualRow < 0 || targetVisualRow >= dockRowTileIndices.size) return -1
        val targetIndices = dockRowTileIndices.get(targetVisualRow)
        if (targetIndices!!.isEmpty()) return -1
        if (fromIdx < 0 || fromIdx >= dockTiles.size) return targetIndices.get(0)

        val fromTile = dockTiles.get(fromIdx)
        if (fromTile!!.getWidth() > 0 && dockTiles.get(targetIndices.get(0))!!.getWidth() > 0) {
            val fromCx = getTileCenterXInDock(fromTile)
            var bestIdx = targetIndices.get(0)
            var bestDist = java.lang.Float.MAX_VALUE
            for (candIdx in targetIndices) {
                if (candIdx < 0 || candIdx >= dockTiles.size) continue
                val dist = Math.abs(getTileCenterXInDock(dockTiles.get(candIdx)) - fromCx)
                if (dist < bestDist) {
                    bestDist = dist
                    bestIdx = candIdx
                }
            }
            return bestIdx
        }
        val fromRow = if (fromIdx < dockTileRowOf.size) dockTileRowOf.get(fromIdx) else 0
        val fromIndices =
            if ((fromRow >= 0 && fromRow < dockRowTileIndices.size)) dockRowTileIndices.get(fromRow)
            else null
        if (fromIndices != null && fromIndices.size > 1) {
            val pos = fromIndices.indexOf(fromIdx)
            if (pos >= 0) {
                val frac = pos / (fromIndices.size - 1).toFloat()
                val tPos = Math.round(frac * (targetIndices.size - 1))
                return targetIndices.get(Math.max(0, Math.min(tPos, targetIndices.size - 1)))
            }
        }
        return targetIndices.get(0)
    }

    private fun endDockMove() {
        stopDockWiggle()
        val idx = moveDockIdx
        moveDockIdx = -1
        if (idx >= 0 && idx < dockEntries.size && idx < dockTiles.size) {
            updateDockTooltip(dockTiles.get(idx), dockEntries.get(idx)!!.label)
            focusDock(idx)
        }
    }

    private fun startDockWiggle(v: View?) {
        stopDockWiggle()
        moveWiggle = ObjectAnimator.ofFloat<View?>(v, View.ROTATION, -2f, 2f)
        moveWiggle!!.setDuration(120)
        moveWiggle!!.setRepeatCount(ValueAnimator.INFINITE)
        moveWiggle!!.setRepeatMode(ValueAnimator.REVERSE)
        moveWiggle!!.start()
    }

    private fun stopDockWiggle() {
        if (moveWiggle != null) {
            moveWiggle!!.cancel()
            val t = moveWiggle!!.getTarget()
            if (t is View) (t as View).setRotation(0f)
            moveWiggle = null
        }
    }

    fun focusDockPreserveState(idx: Int) {
        if (dockTiles.isEmpty()) return
        val clamped = Math.max(0, Math.min(idx, dockTiles.size - 1))
        focusedDockIdx = clamped
        val tile = dockTiles.get(clamped)
        if (tile!!.isFocused()) {
            return
        }
        tile.requestFocus()
    }

    fun focusDock(idx: Int) {
        if (dockTiles.isEmpty()) return
        val clamped = Math.max(0, Math.min(idx, dockTiles.size - 1))
        focusedDockIdx = clamped
        val tile = dockTiles.get(clamped)
        val alreadyFocused = tile!!.isFocused()
        tile.requestFocus()
        // Coming back to Home with focus still on the same dock tile fires no focus change,
        // so the popup/shelf has to be told directly.
        if (alreadyFocused && moveDockIdx < 0 && clamped < dockEntries.size) {
            host.prefs!!.edit()!!.putInt("last_dock_idx", clamped)!!.apply()
            val entry = dockEntries.get(clamped)
            updateDockTooltip(tile, entry!!.label)
            val pkg = entry.pkg
            val isGear = GEAR_KEY == entry.key
            val isMore = MORE_KEY == entry.key
            val popup = if (isGear || isMore) null else watchPopupFor(pkg)
            if (popup != null) popup.onTileFocus(tile, pkg, true)
            onDockTileFocusForShelf(tile, entry, isGear, isMore, popup, true)
        }
    }

    fun invalidateAppLogoCache(a: MainActivity.AppEntry?) {
        if (a == null) {
            logoCache.clear()
            return
        }
        if (a.key != null) logoCache.remove(a.key)
        if (a.pkg != null) logoCache.remove(a.pkg)
    }

    fun getSquareAppIcon(a: MainActivity.AppEntry?): Bitmap? {
        if (a == null) return null
        val cacheKey = if (a.key != null) a.key else a.pkg
        if (cacheKey != null && logoCache.containsKey(cacheKey)) {
            return logoCache.get(cacheKey)
        }
        if (CustomMedia.hasCustomAppIcon(host, a.key, a.pkg)) {
            val custom = CustomMedia.getCustomAppIcon(host, a.key, a.pkg)
            if (custom != null && !custom.isRecycled()) {
                val scaled =
                    if (((custom.getPixel(0, 0).ushr(24)) == 255))
                        Bitmap.createScaledBitmap(custom, 192, 192, true)
                    else CustomMedia.prepareFullBleedAppIcon(custom, 192, 192)
                if (cacheKey != null && scaled != null) {
                    logoCache.put(cacheKey, scaled)
                }
                return scaled
            }
        }
        var bmp = getSquareAppLogo(a.pkg)
        if (bmp == null) {
            bmp = buildFullSquareIcon(a)
        }
        if (cacheKey != null) {
            logoCache.put(cacheKey, bmp)
        }
        return bmp
    }

    fun getSquareAppLogo(pkg: String?): Bitmap? {
        if (pkg == null || pkg.isEmpty()) return null
        if (logoCache.containsKey(pkg)) return logoCache.get(pkg)
        val bmp = loadSquareAppLogoAsset(host, pkg)
        logoCache.put(pkg, bmp)
        return bmp
    }

    fun getSpecialDockIconBitmap(assetPath: String?): Bitmap? {
        if (assetPath == null || assetPath.isEmpty()) return null
        if (logoCache.containsKey(assetPath)) return logoCache.get(assetPath)
        val raw = Scenes.loadAssetBitmap(host, assetPath, 192, 192)
        if (raw != null) {
            logoCache.put(assetPath, raw)
        }
        return raw
    }

    // ---------------------------------------------------------------- Gear Popup & Sleep Sheet

    fun showGearSheet(returnTo: View?) {
        closeSheet()
        sheetReturnFocus = returnTo
        sheetLayer = FrameLayout(host)
        sheetLayer!!.setClickable(true)
        sheetLayer!!.setClipChildren(false)
        sheetLayer!!.setClipToPadding(false)
        if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
            shelfBox!!.animate()!!.alpha(0f).setDuration(150).start()
        }
        if (dashboardBox != null && dashboardBox!!.getVisibility() == View.VISIBLE) {
            dashboardBox!!.animate()!!.alpha(0f).setDuration(150).start()
        }

        HomeSheets.gear(this, returnTo)
    }

    fun showSleepSheet() {
        closeSheet()
        sheetReturnFocus = moonBtn
        sheetLayer = FrameLayout(host)
        sheetLayer!!.setClickable(true)
        host.addBlurredBackdrop(sheetLayer, -0x78000000)

        HomeSheets.timer(this)
    }

    fun closeSheetImmediate() {
        if (sheetLayer == null) return
        val l = sheetLayer
        sheetLayer = null
        sheetReturnFocus = null
        if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
            shelfBox!!.animate()!!.cancel()
            shelfBox!!.setAlpha(1f)
        }
        if (dashboardBox != null && dashboardBox!!.getVisibility() == View.VISIBLE) {
            dashboardBox!!.animate()!!.cancel()
            dashboardBox!!.setAlpha(1f)
        }
        l!!.animate()!!.cancel()
        host.root!!.removeView(l)
    }

    fun closeSheet() {
        if (sheetLayer == null) return
        val l = sheetLayer
        sheetLayer = null
        if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
            shelfBox!!.animate()!!.alpha(1f).setDuration(150).start()
        }
        if (dashboardBox != null && dashboardBox!!.getVisibility() == View.VISIBLE) {
            dashboardBox!!.animate()!!.alpha(1f).setDuration(150).start()
        }
        l!!
            .animate()!!
            .alpha(0f)
            .setDuration(150)
            .withEndAction({ host.root!!.removeView(l) })
            .start()
        if (sheetReturnFocus != null && sheetReturnFocus!!.isAttachedToWindow()) {
            sheetReturnFocus!!.requestFocus()
        } else if (Scenes.isScenesLook(host)) {
            focusDock(focusedDockIdx)
        } else {
            host.goTop()
        }
        sheetReturnFocus = null
    }

    // ---------------------------------------------------------------- D-pad Key Handling in Scenes
    // Mode

    fun dispatchKey(ev: KeyEvent): Boolean {
        val k = ev.getKeyCode()
        val down = ev.getAction() == KeyEvent.ACTION_DOWN

        if (sheetLayer != null) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (!down) closeSheet()
                return true
            }
            if (k == KeyEvent.KEYCODE_MENU && !down) {
                val sf = host.getCurrentFocus()
                if (sf != null && sf.isLongClickable()) {
                    sf.performLongClick()
                    return true
                }
            }
            return false
        }

        if (moveDockIdx >= 0) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (down) moveDockBy(-1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) moveDockBy(1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (down) moveDockVertical(-1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down) moveDockVertical(1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_ESCAPE -> {
                    if (down) endDockMove()
                    return true
                }
                else -> return true
            }
        }

        val f = host.getCurrentFocus()

        if (k == KeyEvent.KEYCODE_MENU && !down) {
            val dIdx = dockTiles.indexOf(f)
            if (dIdx >= 0 && dIdx < dockEntries.size) {
                val a = dockEntries.get(dIdx)
                if (GEAR_KEY != a!!.key && MORE_KEY != a.key) {
                    showDockAppMenu(dIdx, a, f)
                    return true
                }
            }
            host.showControlCenter()
            return true
        }

        if (k == KeyEvent.KEYCODE_BACK) {
            if (down) {
                backDownInHome = true
            } else if (backDownInHome) {
                backDownInHome = false
                if (moreExpanded) {
                    toggleMoreApps()
                } else if (!isAnyDockTileFocused) {
                    focusDock(focusedDockIdx)
                }
            }
            return true
        }

        // Top Bar navigation
        val whoVisible = whoBar != null && whoBar!!.getVisibility() == View.VISIBLE
        val wxVisible = weatherBtn != null && weatherBtn!!.getVisibility() == View.VISIBLE
        val searchVisible = searchBtn != null && searchBtn!!.getVisibility() == View.VISIBLE
        if (f === whoBar || f === weatherBtn || f === searchBtn || f === moonBtn) {
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) {
                    if (f === whoBar) {
                        if (wxVisible) weatherBtn!!.requestFocus()
                        else if (searchVisible) searchBtn!!.requestFocus()
                        else moonBtn!!.requestFocus()
                    } else if (f === weatherBtn) {
                        if (searchVisible) searchBtn!!.requestFocus() else moonBtn!!.requestFocus()
                    } else if (f === searchBtn) {
                        moonBtn!!.requestFocus()
                    }
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down) {
                    if (f === moonBtn) {
                        if (searchVisible) searchBtn!!.requestFocus()
                        else if (wxVisible) weatherBtn!!.requestFocus()
                        else if (whoVisible) whoBar!!.requestFocus()
                    } else if (f === searchBtn) {
                        if (wxVisible) weatherBtn!!.requestFocus()
                        else if (whoVisible) whoBar!!.requestFocus()
                    } else if (f === weatherBtn && whoVisible) {
                        whoBar!!.requestFocus()
                    }
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    if (isDashboardShowing && !dashboardCards.isEmpty()) {
                        focusRememberedDashboardCard()
                    } else if (
                        shelfBox!!.getVisibility() == View.VISIBLE && !shelfCards.isEmpty()
                    ) {
                        cwSourceDockIdx = -1
                        cwSourceDockRow = -1
                        shelfCards.get(shelfCards.size - 1)!!.requestFocus()
                    } else {
                        focusDock(focusedDockIdx)
                    }
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) return true
        }

        // Home Dashboard navigation
        val dbIdx = dashboardCards.indexOf(f)
        if (dbIdx >= 0) {
            if (HomeDashboard.isMovingWidget) {
                if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (down) HomeDashboard.moveActiveWidget(host, -1)
                    return true
                }
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (down) HomeDashboard.moveActiveWidget(host, 1)
                    return true
                }
                if (
                    k == KeyEvent.KEYCODE_BACK ||
                        k == KeyEvent.KEYCODE_DPAD_UP ||
                        k == KeyEvent.KEYCODE_DPAD_DOWN
                ) {
                    if (down) HomeDashboard.endMovingWidget(host)
                    return true
                }
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && dbIdx > 0) dashboardCards.get(dbIdx - 1)!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && dbIdx + 1 < dashboardCards.size)
                    dashboardCards.get(dbIdx + 1)!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) moonBtn!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) focusDock(focusedDockIdx)
                return true
            }
        }

        // WatchPopup top-row UP: if entered from a lower dock row (Row 2 / Row 3), climb to the
        // dock row above!
        if (k == KeyEvent.KEYCODE_DPAD_UP && cwSourceDockRow > 0) {
            for (p in watchPopups) {
                if (p!!.isTopRowFocus(f)) {
                    if (down) {
                        val aboveIdx =
                            findNearestDockTileInRow(cwSourceDockRow - 1, cwSourceDockIdx)
                        cwSourceDockRow = -1
                        cwSourceDockIdx = -1
                        if (aboveIdx >= 0) {
                            focusDock(aboveIdx)
                        } else {
                            moonBtn!!.requestFocus()
                        }
                    }
                    return true
                }
            }
        }

        // Keep Watching Shelf navigation
        val sIdx = shelfCards.indexOf(f)
        if (sIdx >= 0) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && sIdx > 0) shelfCards.get(sIdx - 1)!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && sIdx + 1 < shelfCards.size) shelfCards.get(sIdx + 1)!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) {
                    if (cwSourceDockRow > 0) {
                        val aboveIdx =
                            findNearestDockTileInRow(cwSourceDockRow - 1, cwSourceDockIdx)
                        cwSourceDockRow = -1
                        cwSourceDockIdx = -1
                        if (aboveIdx >= 0) {
                            focusDock(aboveIdx)
                        } else {
                            moonBtn!!.requestFocus()
                        }
                    } else {
                        cwSourceDockRow = -1
                        cwSourceDockIdx = -1
                        moonBtn!!.requestFocus()
                    }
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    val retIdx =
                        if ((cwSourceDockIdx >= 0 && cwSourceDockIdx < dockTiles.size))
                            cwSourceDockIdx
                        else focusedDockIdx
                    cwSourceDockRow = -1
                    cwSourceDockIdx = -1
                    focusDock(retIdx)
                }
                return true
            }
        }

        // Bottom Dock navigation
        val dIdx = dockTiles.indexOf(f)
        if (dIdx >= 0) {
            val n = dockTiles.size
            val curRow = if (dIdx < dockTileRowOf.size) dockTileRowOf.get(dIdx) else 0
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && n > 1) focusDock((dIdx - 1 + n) % n)
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && n > 1) focusDock((dIdx + 1) % n)
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) {
                    flushPendingDockFocusSync()
                    if (focusWatchPopupRow(f)) {
                        // Moved into the continue-watching popup above the tile.
                        cwSourceDockIdx = dIdx
                        cwSourceDockRow = curRow
                    } else if (
                        shelfBox!!.getVisibility() == View.VISIBLE &&
                            !shelfCards.isEmpty() &&
                            !shelfHiding
                    ) {
                        // Option B: 1st UP enters this app's Continue Watching; 2nd UP from CW
                        // climbs to row above (or Top Bar on Row 1).
                        cwSourceDockIdx = dIdx
                        cwSourceDockRow = curRow
                        shelfCards.get(0)!!.requestFocus()
                    } else if (curRow > 0) {
                        val aboveIdx = findNearestDockTileInRow(curRow - 1, dIdx)
                        if (aboveIdx >= 0) focusDock(aboveIdx)
                    } else if (isDashboardShowing && !dashboardCards.isEmpty()) {
                        focusRememberedDashboardCard()
                    } else {
                        moonBtn!!.requestFocus()
                    }
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down && curRow + 1 < dockRowTileIndices.size) {
                    val downIdx = findNearestDockTileInRow(curRow + 1, dIdx)
                    if (downIdx >= 0) focusDock(downIdx)
                }
                return true
            }
        }

        return false
    }

    companion object {

        val GEAR_KEY = "scene:gear"
        val MORE_KEY = "scene:more"

        private val KEY_WEATHER_SHORTCUT = "home_weather_shortcut"
        private val KEY_SEARCH_SHORTCUT = "home_search_shortcut"

        fun isWeatherShortcutEnabled(c: android.content.Context?): Boolean {
            if (c == null) return true
            return Profiles.homePrefs(c)!!.getBoolean(KEY_WEATHER_SHORTCUT, true)
        }

        fun setWeatherShortcutEnabled(c: android.content.Context?, enabled: Boolean) {
            if (c == null) return
            Profiles.homePrefs(c)!!.edit()!!.putBoolean(KEY_WEATHER_SHORTCUT, enabled)!!.apply()
        }

        fun isSearchShortcutEnabled(c: android.content.Context?): Boolean {
            if (c == null) return true
            return Profiles.homePrefs(c)!!.getBoolean(KEY_SEARCH_SHORTCUT, true)
        }

        fun setSearchShortcutEnabled(c: android.content.Context?, enabled: Boolean) {
            if (c == null) return
            Profiles.homePrefs(c)!!.edit()!!.putBoolean(KEY_SEARCH_SHORTCUT, enabled)!!.apply()
        }

        val MAX_SHELF_ITEMS = 5

        // ---------------------------------------------------------------- Keep Watching Glass
        // Shelf

        /** Where the Keep Watching shelf sits. WatchPopup lines its row up with the same spot. */
        val SHELF_LEFT_DP = 40f
        val SHELF_TOP_DP = 336f
        val SHELF_HEADER_GAP_DP = 7f
        val SHELF_CARD_W_DP = 282f
        val SHELF_CARD_H_DP = 64f
        val SHELF_CARD_GAP_DP = 12f

        fun createSmoothSquircleDrawable(
            bmp: Bitmap?,
            cornerRadiusPx: Float,
            zoom: Float,
            bgColor: Int,
        ): Drawable? {
            if (bmp == null || bmp.isRecycled()) return null
            val paint =
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            val shader =
                android.graphics.BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            paint.setShader(shader)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            bgPaint.setStyle(Paint.Style.FILL)
            bgPaint.setColor(bgColor)
            val matrix = android.graphics.Matrix()
            val dstRect = RectF()
            return object : Drawable() {
                protected override fun onBoundsChange(bounds: Rect) {
                    super.onBoundsChange(bounds)
                    dstRect.set(bounds)
                    val vw = bounds.width().toFloat()
                    val vh = bounds.height().toFloat()
                    val bw = bmp.getWidth().toFloat()
                    val bh = bmp.getHeight().toFloat()
                    if (vw > 0 && vh > 0 && bw > 0 && bh > 0) {
                        val scale = Math.max(vw / bw, vh / bh) * zoom
                        val dx = bounds.left + (vw - bw * scale) * 0.5f
                        val dy = bounds.top + (vh - bh * scale) * 0.5f
                        matrix.reset()
                        matrix.setScale(scale, scale)
                        matrix.postTranslate(dx, dy)
                        shader.setLocalMatrix(matrix)
                    }
                }

                public override fun draw(canvas: Canvas) {
                    if (dstRect.isEmpty()) return
                    if (bgColor != 0) {
                        canvas.drawRoundRect(dstRect, cornerRadiusPx, cornerRadiusPx, bgPaint)
                    }
                    canvas.drawRoundRect(dstRect, cornerRadiusPx, cornerRadiusPx, paint)
                }

                public override fun setAlpha(alpha: Int) {
                    paint.setAlpha(alpha)
                    bgPaint.setAlpha(alpha)
                }

                public override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
                    paint.setColorFilter(colorFilter)
                }

                public override fun getOpacity(): Int {
                    return android.graphics.PixelFormat.TRANSLUCENT
                }
            }
        }

        fun hasWhiteCorners(bmp: Bitmap?): Boolean {
            if (bmp == null || bmp.isRecycled()) return false
            val w = bmp.getWidth()
            val h = bmp.getHeight()
            if (w <= 4 || h <= 4) return false
            val pts =
                arrayOf<FloatArray?>(
                    floatArrayOf(0.14f, 0.14f),
                    floatArrayOf(0.86f, 0.14f),
                    floatArrayOf(0.14f, 0.86f),
                    floatArrayOf(0.86f, 0.86f),
                    floatArrayOf(0.50f, 0.08f),
                    floatArrayOf(0.50f, 0.92f),
                    floatArrayOf(0.08f, 0.50f),
                    floatArrayOf(0.92f, 0.50f),
                )
            var sumLum = 0f
            var count = 0
            for (pt in pts) {
                val px = Math.max(0, Math.min(w - 1, Math.round(pt!![0] * (w - 1))))
                val py = Math.max(0, Math.min(h - 1, Math.round(pt[1] * (h - 1))))
                val c = bmp.getPixel(px, py)
                if (Color.alpha(c) < 128) continue
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                sumLum += (0.2126f * r + 0.7152f * g + 0.0722f * b)
                count++
            }
            return count > 0 && (sumLum / count) >= 0.78f
        }

        fun createIconFocusRingDrawable(
            cornerRadiusPx: Float,
            strokeWidthPx: Float,
            useBlackRing: Boolean,
        ): Drawable {
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            ringPaint.setStyle(Paint.Style.STROKE)
            ringPaint.setStrokeWidth(strokeWidthPx)
            ringPaint.setColor(if (useBlackRing) -0xeeeeec else Color.WHITE)

            val ringRect = RectF()
            return object : Drawable() {
                protected override fun onBoundsChange(bounds: Rect) {
                    super.onBoundsChange(bounds)
                    val half = strokeWidthPx * 0.5f
                    ringRect.set(
                        bounds.left + half,
                        bounds.top + half,
                        bounds.right - half,
                        bounds.bottom - half,
                    )
                }

                public override fun draw(canvas: Canvas) {
                    if (ringRect.isEmpty()) return
                    val r = Math.max(1f, cornerRadiusPx - strokeWidthPx * 0.5f)
                    canvas.drawRoundRect(ringRect, r, r, ringPaint)
                }

                public override fun setAlpha(alpha: Int) {
                    ringPaint.setAlpha(alpha)
                }

                public override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
                    ringPaint.setColorFilter(colorFilter)
                }

                public override fun getOpacity(): Int {
                    return android.graphics.PixelFormat.TRANSLUCENT
                }
            }
        }

        fun computeDockMaxApps(
            c: android.content.Context?,
            scalePct: Int,
            dockRows: Int,
            hasOtherApps: Boolean,
        ): Int {
            if (c == null) return 10
            val sc = Ui.screen(c)
            val u = Ui.unit(c)
            val scale = Math.max(50, Math.min(150, scalePct)) / 100f
            val tileSize = Math.max(Math.round(26f * u), Math.round(54f * u * scale))
            val tileGap = Math.max(Math.round(4f * u), Math.round(10f * u * scale))
            val padH = Math.max(Math.round(8f * u), Math.round(13f * u * scale))
            val maxDockInnerW = Math.max(tileSize * 4, sc.x - Math.round(72f * u) - 2 * padH)
            val maxColsFit = Math.max(4, (maxDockInnerW + tileGap) / (tileSize + tileGap))
            val cols = Math.min(12, maxColsFit)
            val rows = Math.max(1, Math.min(3, dockRows))
            val totalSlots = cols * rows
            return if (hasOtherApps) Math.max(1, totalSlots - 2) else Math.max(1, totalSlots - 1)
        }

        fun resolveSquareAppIcon(ctx: Context?, a: MainActivity.AppEntry?): Bitmap? {
            if (a == null) return null
            if (ctx != null && CustomMedia.hasCustomAppIcon(ctx, a.key, a.pkg)) {
                val custom = CustomMedia.getCustomAppIcon(ctx, a.key, a.pkg)
                if (custom != null && !custom.isRecycled()) {
                    return if (((custom.getPixel(0, 0).ushr(24)) == 255))
                        Bitmap.createScaledBitmap(custom, 192, 192, true)
                    else CustomMedia.prepareFullBleedAppIcon(custom, 192, 192)
                }
            }
            val bmp = if (ctx != null) loadSquareAppLogoAsset(ctx, a.pkg) else null
            return if (bmp != null) bmp else buildFullSquareIcon(a)
        }

        fun buildFullSquareIcon(a: MainActivity.AppEntry): Bitmap? {
            val s = 192
            val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

            if (MainActivity.INPUTS_KEY == a.key) {
                p.setShader(
                    LinearGradient(
                        0f,
                        0f,
                        0f,
                        s.toFloat(),
                        -0x91918d,
                        -0xd3d3d2,
                        Shader.TileMode.CLAMP,
                    )
                )
                c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
                val g = Glyphs.get("input", Math.round(s * 0.52f), Color.WHITE)
                c.drawBitmap(g!!, (s - g.getWidth()) / 2f, (s - g.getHeight()) / 2f, null)
                return out
            }
            if (MainActivity.PRESENT_KEY == a.key) {
                p.setShader(
                    LinearGradient(
                        0f,
                        0f,
                        0f,
                        s.toFloat(),
                        -0xa97d01,
                        -0xd4af34,
                        Shader.TileMode.CLAMP,
                    )
                )
                c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
                val g = Glyphs.get("present", Math.round(s * 0.52f), Color.WHITE)
                c.drawBitmap(g!!, (s - g.getWidth()) / 2f, (s - g.getHeight()) / 2f, null)
                return out
            }
            val isPlayStore = "com.android.vending" == a.pkg
            if (isPlayStore) {
                c.drawColor(-0x1)
            } else {
                val baseCol = if (a.color != 0) a.color else -0xdbd9d2
                val hsv = FloatArray(3)
                Color.colorToHSV(baseCol, hsv)
                val topCol =
                    Color.HSVToColor(
                        floatArrayOf(
                            hsv[0],
                            Math.min(1f, hsv[1] * 0.9f),
                            Math.max(0.28f, Math.min(0.85f, hsv[2] * 1.35f)),
                        )
                    )
                val botCol =
                    Color.HSVToColor(
                        floatArrayOf(
                            hsv[0],
                            Math.min(1f, hsv[1]),
                            Math.max(0.14f, Math.min(0.55f, hsv[2] * 0.85f)),
                        )
                    )
                p.setShader(
                    LinearGradient(0f, 0f, 0f, s.toFloat(), topCol, botCol, Shader.TileMode.CLAMP)
                )
                c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
                p.setShader(null)
            }

            if (
                android.os.Build.VERSION.SDK_INT >= 26 &&
                    a.icon is android.graphics.drawable.AdaptiveIconDrawable
            ) {
                val aid = a.icon as android.graphics.drawable.AdaptiveIconDrawable?
                val bgD = aid!!.getBackground()
                val fgD = aid.getForeground()
                // Expand adaptive 108dp layers by 24% around the 72dp safe zone so they bleed
                // edge-to-edge in a square
                val inset = -Math.round(s * 0.24f)
                if (bgD != null && !isPlayStore) {
                    val old = bgD.copyBounds()
                    bgD.setBounds(inset, inset, s - inset, s - inset)
                    bgD.draw(c)
                    bgD.setBounds(old)
                }
                if (fgD != null) {
                    val old = fgD.copyBounds()
                    fgD.setBounds(inset, inset, s - inset, s - inset)
                    fgD.draw(c)
                    fgD.setBounds(old)
                }
                return out
            }

            if (a.icon != null) {
                val rawW = Math.max(128, a.icon!!.getIntrinsicWidth())
                val rawH = Math.max(128, a.icon!!.getIntrinsicHeight())
                // Avoid wide 16:9 banner icons being squished; if it's a wide banner, center-crop
                // or extract icon
                if (rawW > rawH * 1.35f) {
                    val tmp = Bitmap.createBitmap(rawW, rawH, Bitmap.Config.ARGB_8888)
                    val tc = Canvas(tmp)
                    val old = a.icon!!.copyBounds()
                    a.icon!!.setBounds(0, 0, rawW, rawH)
                    a.icon!!.draw(tc)
                    a.icon!!.setBounds(old)
                    val cropSz = rawH
                    val sx = (rawW - cropSz) / 2
                    val zoom = 10
                    c.drawBitmap(
                        tmp,
                        Rect(sx, 0, sx + cropSz, cropSz),
                        Rect(-zoom, -zoom, s + zoom, s + zoom),
                        p,
                    )
                    tmp.recycle()
                    return out
                }
                val tmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                val tc = Canvas(tmp)
                val old = a.icon!!.copyBounds()
                a.icon!!.setBounds(0, 0, s, s)
                a.icon!!.draw(tc)
                a.icon!!.setBounds(old)

                // Trim transparent padding around legacy icons so they fill the square nicely
                val px = IntArray(s * s)
                tmp.getPixels(px, 0, s, 0, 0, s, s)
                var minX = s
                var minY = s
                var maxX = 0
                var maxY = 0
                for (y in 0 until s) {
                    for (x in 0 until s) {
                        if (Color.alpha(px[y * s + x]) > 32) {
                            if (x < minX) minX = x
                            if (x > maxX) maxX = x
                            if (y < minY) minY = y
                            if (y > maxY) maxY = y
                        }
                    }
                }
                if (maxX > minX && maxY > minY) {
                    val bw = maxX - minX + 1
                    val bh = maxY - minY + 1
                    val nearlySquare = Math.abs(bw - bh) <= Math.max(bw, bh) * 0.18f
                    // Sample an inner inset (14% in from trimmed bounds) so rounded-square legacy
                    // icons (like Kodi, Stremio, Projectivy)
                    // are detected as full-bleed icons and zoomed past their rounded corners!
                    val insetX = Math.max(6, Math.round(bw * 0.14f))
                    val insetY = Math.max(6, Math.round(bh * 0.14f))
                    val cx0 = minX + insetX
                    val cy0 = minY + insetY
                    val cx1 = maxX - insetX
                    val cy1 = maxY - insetY
                    val filledBody =
                        (nearlySquare &&
                            cx1 > cx0 &&
                            cy1 > cy0 &&
                            Color.alpha(px[cy0 * s + cx0]) > 200 &&
                            Color.alpha(px[cy0 * s + cx1]) > 200 &&
                            Color.alpha(px[cy1 * s + cx0]) > 200 &&
                            Color.alpha(px[cy1 * s + cx1]) > 200)
                    val src = Rect(minX, minY, maxX + 1, maxY + 1)
                    if (filledBody) {
                        // Paint background with the icon's own top/bottom edge colors and zoom out
                        // any rounded corner border
                        val topEdge = px[(minY + insetY) * s + (minX + bw / 2)]
                        val botEdge = px[(maxY - insetY) * s + (minX + bw / 2)]
                        if (Color.alpha(topEdge) > 180 && Color.alpha(botEdge) > 180) {
                            p.setShader(
                                LinearGradient(
                                    0f,
                                    0f,
                                    0f,
                                    s.toFloat(),
                                    topEdge or -0x1000000,
                                    botEdge or -0x1000000,
                                    Shader.TileMode.CLAMP,
                                )
                            )
                            c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
                            p.setShader(null)
                        }
                        val zoom =
                            Math.round(
                                s * 0.06f
                            ) // +15px zoom on 256x256 to eliminate rounded corner gaps
                        c.drawBitmap(tmp, src, Rect(-zoom, -zoom, s + zoom, s + zoom), p)
                    } else {
                        val pad = Math.round(s * 0.10f)
                        c.drawBitmap(tmp, src, Rect(pad, pad, s - pad, s - pad), p)
                    }
                } else {
                    c.drawBitmap(tmp, 0f, 0f, p)
                }
                tmp.recycle()
            }
            return out
        }

        fun loadSquareAppLogoAsset(ctx: Context?, pkg: String?): Bitmap? {
            if (ctx == null || pkg == null || pkg.isEmpty()) return null
            val assetName = mapPkgToLogoAsset(pkg)
            var bmp: Bitmap? = null
            if (assetName != null) {
                val raw = Scenes.loadAssetBitmap(ctx, "app-logos/" + assetName, 192, 192)
                if (raw != null) {
                    val s = 192
                    val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
                    val cv = Canvas(out)
                    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    if ("com.google.android.youtube.tv.png" == assetName) {
                        // Official YouTube squircle look: crisp white tile with centered red
                        // YouTube badge
                        cv.drawColor(-0x1)
                        val padX = Math.round(s * 0.22f)
                        val badgeW = s - padX * 2
                        val badgeH =
                            Math.round(
                                badgeW * (raw.getHeight().toFloat() / Math.max(1, raw.getWidth()))
                            )
                        val topY = (s - badgeH) / 2
                        cv.drawBitmap(raw, null, Rect(padX, topY, padX + badgeW, topY + badgeH), p)
                    } else {
                        val zoom = 5
                        cv.drawBitmap(raw, null, Rect(-zoom, -zoom, s + zoom, s + zoom), p)
                    }
                    if (raw != out) raw.recycle()
                    bmp = out
                }
            }
            return bmp
        }

        private fun mapPkgToLogoAsset(pkg: String): String? {
            when (pkg) {
                "com.google.android.youtube.tv",
                "com.google.android.youtube.tvkids",
                "org.smarttube.stable",
                "com.liskovsoft.smarttubetv.beta" -> return "com.google.android.youtube.tv.png"
                "com.netflix.ninja" -> return "com.netflix.ninja.png"
                "com.disney.disneyplus",
                "in.startv.hotstar" -> return "com.disney.disneyplus.png"
                "com.amazon.amazonvideo.livingroom",
                "com.amazon.avod.thirdpartyclient" -> return "com.amazon.amazonvideo.livingroom.png"
                "com.apple.atve.androidtv.appletv" -> return "com.apple.atve.androidtv.appletv.png"
                "com.spotify.tv.android",
                "com.spotify.music" -> return "com.spotify.tv.android.png"
                "tv.twitch.android.app" -> return "tv.twitch.android.app.png"
                "com.wbd.stream",
                "com.hbo.hbonow" -> return "com.wbd.stream.png"
                "com.cbs.ca",
                "com.cbs.ott" -> return "com.cbs.ca.png"
                "au.net.abc.iview" -> return "au.net.abc.iview.png"
                "com.sbs.ondemand.tv" -> return "com.sbs.ondemand.tv.png"
                "au.com.ninenow.ctv" -> return "au.com.ninenow.ctv.png"
                "com.swm.live" -> return "com.swm.live.png"
                "au.com.tenplay" -> return "au.com.tenplay.png"
                "au.com.stan.and" -> return "au.com.stan.and.png"
                "au.com.kayosports.tv" -> return "au.com.kayosports.tv.png"
                "au.com.streamotion.ares.tv" -> return "au.com.streamotion.ares.tv.png"
                "au.com.foxtel.atv" -> return "au.com.foxtel.atv.png"
                else -> return null
            }
        }
    }
}
