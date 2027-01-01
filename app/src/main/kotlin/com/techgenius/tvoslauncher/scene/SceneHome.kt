package com.techgenius.tvoslauncher.scene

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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.home.invalidateGlass
import com.techgenius.tvoslauncher.media.NuvioCloud
import com.techgenius.tvoslauncher.media.StremioCloud
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.media.WatchPopup
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.getCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.hasCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.prefs
import com.techgenius.tvoslauncher.wallpaper.prepareFullBleedAppIcon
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
    val sceneView: SceneView?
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
    internal var focusedDashboardIdx = 0
    internal var dashboardHiding: Boolean = false
    internal val pkgWatchCache =
        java.util.concurrent.ConcurrentHashMap<String?, List<WatchCardData?>?>()
    internal val shelfThumbs = android.util.LruCache<String?, Bitmap?>(32)
    internal var activeShelfTile: View? = null
    internal var activeShelfPkg: String? = null
    internal var shelfLoadGen = 0
    val nuvioCloud: NuvioCloud?
    val stremioCloud: StremioCloud?

    var dockContainer: LinearLayout? = null
    var dockBox: LinearLayout? = null
    internal var dockLabel: DockHint? = null
    val dockTiles: MutableList<View?> = ArrayList<View?>()
    val dockEntries: MutableList<MainActivity.AppEntry?> = ArrayList<MainActivity.AppEntry?>()
    internal val dockRowTileIndices = ArrayList<List<Int>?>()
    internal val dockTileRowOf = ArrayList<Int>()
    internal val dockVisualToBucketRow = ArrayList<Int>()
    internal var cwSourceDockIdx = -1
    internal var cwSourceDockRow = -1

    internal val logoCache = HashMap<String?, Bitmap?>()
    internal val demoArt1: Bitmap? = null
    internal val demoArt2: Bitmap? = null
    internal val demoArt3: Bitmap? = null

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
    internal var suppressCwAnimUntil: Long = 0

    internal val dockClearTopPx: Int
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

    internal val isAnyAppDockTileFocused: Boolean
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

    internal var pendingDockFocusSync: Runnable? = null

    internal var shelfHiding: Boolean = false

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

    internal var lastWatchSig: String? = ""

    internal val isAnyDockTileFocused: Boolean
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
        this.sceneView = SceneView(host)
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

    internal fun dp(u: Float): Int {
        return host.dp(u)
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

    companion object {

        val GEAR_KEY = "scene:gear"
        val MORE_KEY = "scene:more"

        internal val KEY_WEATHER_SHORTCUT = "home_weather_shortcut"
        internal val KEY_SEARCH_SHORTCUT = "home_search_shortcut"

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

        internal fun mapPkgToLogoAsset(pkg: String): String? {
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
