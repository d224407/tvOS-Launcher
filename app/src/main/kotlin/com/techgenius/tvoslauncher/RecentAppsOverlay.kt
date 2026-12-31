package com.techgenius.tvoslauncher

import android.animation.ObjectAnimator
import android.app.ActivityManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashSet
import java.util.Locale

/**
 * tvOS Recent Apps Manager / App Switcher overlay (ported from tvOS_2.0.3-standard-release) with
 * blurry Liquid Glass UI. Can be opened over ANY app via Button Mapper
 * ([WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY]) or on the Home Screen.
 */
object RecentAppsOverlay {

    private var activeWm: WindowManager? = null
    private var activeRoot: FrameLayout? = null
    private var activeScroll: HorizontalScrollView? = null
    private var activeRow: LinearLayout? = null
    private var activeRamText: TextView? = null
    private var activeRamTrack: View? = null
    private var activeRamFill: View? = null
    private var activeEmptyView: View? = null
    private var activeHintView: View? = null
    private var scrollAnimator: ObjectAnimator? = null
    private var currentScrollX: Int = 0
    private var cachedSceneBlur: Bitmap? = null
    private var activeOwnedBackdrop: Bitmap? = null

    private val MAIN = Handler(Looper.getMainLooper())
    private val SCROLL_EASE = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val ENTER_DECEL = DecelerateInterpolator(1.8f)

    private val LOGO_ASSETS = HashMap<String?, String?>()

    val isShowing: Boolean
        get() {
            return activeRoot != null
        }

    init {
        LOGO_ASSETS.put("com.netflix.ninja", "com.netflix.ninja.png")
        LOGO_ASSETS.put("com.netflix.mediaclient", "com.netflix.ninja.png")
        LOGO_ASSETS.put("com.google.android.youtube.tv", "com.google.android.youtube.tv.png")
        LOGO_ASSETS.put("com.google.android.youtube.tvkids", "com.google.android.youtube.tv.png")
        LOGO_ASSETS.put("org.smarttube.stable", "com.google.android.youtube.tv.png")
        LOGO_ASSETS.put("com.liskovsoft.smarttubetv.beta", "com.google.android.youtube.tv.png")
        LOGO_ASSETS.put("com.teamsmart.videomanager.tv", "com.google.android.youtube.tv.png")
        LOGO_ASSETS.put(
            "com.amazon.amazonvideo.livingroom",
            "com.amazon.amazonvideo.livingroom.png",
        )
        LOGO_ASSETS.put("com.amazon.avod.thirdpartyclient", "com.amazon.amazonvideo.livingroom.png")
        LOGO_ASSETS.put("com.disney.disneyplus", "com.disney.disneyplus.png")
        LOGO_ASSETS.put("in.startv.hotstar", "com.disney.disneyplus.png")
        LOGO_ASSETS.put("com.apple.atve.androidtv.appletv", "com.apple.atve.androidtv.appletv.png")
        LOGO_ASSETS.put("com.apple.atve.sony.appletv", "com.apple.atve.androidtv.appletv.png")
        LOGO_ASSETS.put("com.spotify.tv.android", "com.spotify.tv.android.png")
        LOGO_ASSETS.put("com.spotify.music", "com.spotify.tv.android.png")
        LOGO_ASSETS.put("com.wbd.stream", "com.wbd.stream.png")
        LOGO_ASSETS.put("com.hbo.hbonow", "com.wbd.stream.png")
        LOGO_ASSETS.put("tv.twitch.android.app", "tv.twitch.android.app.png")
        LOGO_ASSETS.put("tv.twitch.android.viewer", "tv.twitch.android.app.png")
        LOGO_ASSETS.put("com.cbs.ca", "com.cbs.ca.png")
        LOGO_ASSETS.put("com.cbs.ott", "com.cbs.ca.png")
        LOGO_ASSETS.put("au.net.abc.iview", "au.net.abc.iview.png")
        LOGO_ASSETS.put("com.sbs.ondemand.tv", "com.sbs.ondemand.tv.png")
        LOGO_ASSETS.put("au.com.ninenow.ctv", "au.com.ninenow.ctv.png")
        LOGO_ASSETS.put("com.swm.live", "com.swm.live.png")
        LOGO_ASSETS.put("au.com.tenplay", "au.com.tenplay.png")
        LOGO_ASSETS.put("au.com.foxtel.atv", "au.com.foxtel.atv.png")
        LOGO_ASSETS.put("au.com.kayosports.tv", "au.com.kayosports.tv.png")
        LOGO_ASSETS.put("au.com.stan.and", "au.com.stan.and.png")
        LOGO_ASSETS.put("au.com.streamotion.ares.tv", "au.com.streamotion.ares.tv.png")
    }

    private class RecentAppItem {
        var key: String? = null
        var pkg: String? = null
        var label: String? = null
        var component: ComponentName? = null
        var banner: Drawable? = null
        var icon: Drawable? = null
    }

    fun toggle(c: Context?) {
        if (isShowing) {
            dismiss()
            return
        }
        ControlPanelOverlay.dismiss()
        AllAppsOverlay.dismiss()
        SearchOverlayActivity.dismissActive()
        show(c)
    }

    fun show(c: Context?) {
        if (isShowing) {
            dismiss()
        }
        ControlPanelOverlay.dismiss()
        AllAppsOverlay.dismiss()
        SearchOverlayActivity.dismissActive()
        val svc = PowerService.instance
        if (svc != null) {
            try {
                showWindowOverlay(svc)
                return
            } catch (ignored: Exception) {}
        }
        if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
            MainActivity.activeInstance!!.runOnUiThread({
                showInActivity(MainActivity.activeInstance)
            })
            return
        }
        val i =
            Intent(c, MainActivity::class.java)
                .putExtra("panel", "recents")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            c!!.startActivity(i)
        } catch (ignored: Exception) {}
    }

    fun dismiss() {
        MAIN.removeCallbacksAndMessages(null)
        if (scrollAnimator != null) {
            scrollAnimator!!.cancel()
            scrollAnimator = null
        }
        if (activeRoot != null) {
            val root = activeRoot
            val wm = activeWm
            activeRoot = null
            activeWm = null
            activeScroll = null
            activeRow = null
            activeRamText = null
            activeRamTrack = null
            activeRamFill = null
            activeEmptyView = null
            activeHintView = null
            if (wm != null) {
                try {
                    wm.removeViewImmediate(root)
                } catch (ignored: Exception) {}
            } else if (root!!.getParent() is ViewGroup) {
                try {
                    (root.getParent() as ViewGroup).removeView(root)
                } catch (ignored: Exception) {}
            }
            MainActivity.releaseOverlayTreeResources(root)
            if (activeOwnedBackdrop != null) {
                if (!activeOwnedBackdrop!!.isRecycled()) activeOwnedBackdrop!!.recycle()
                activeOwnedBackdrop = null
            }
            if (cachedSceneBlur != null) {
                if (!cachedSceneBlur!!.isRecycled()) cachedSceneBlur!!.recycle()
                cachedSceneBlur = null
            }
        }
    }

    fun clearCaches() {
        if (activeRoot != null) return
        if (activeOwnedBackdrop != null) {
            if (!activeOwnedBackdrop!!.isRecycled()) activeOwnedBackdrop!!.recycle()
            activeOwnedBackdrop = null
        }
        if (cachedSceneBlur != null) {
            if (!cachedSceneBlur!!.isRecycled()) cachedSceneBlur!!.recycle()
            cachedSceneBlur = null
        }
    }

    @JvmOverloads
    fun recordAppUsed(c: Context?, pkg: String?, explicitLaunch: Boolean = false) {
        if (c == null || pkg == null || pkg.isEmpty()) return
        val myPkg = c.getPackageName()
        if (
            (pkg == myPkg ||
                pkg == "com.android.systemui" ||
                pkg.startsWith("com.google.android.inputmethod") ||
                pkg.startsWith("com.android.inputmethod"))
        ) {
            return
        }
        if (!isLaunchableApp(c, pkg)) return

        // 1. Update SharedPreferences("recents") order & clear any old closed_ timestamp
        val recSp = c.getSharedPreferences("recents", Context.MODE_PRIVATE)
        if (!explicitLaunch) {
            val closedAt = recSp!!.getLong("closed_" + pkg, 0L)
            if (closedAt > 0L && (System.currentTimeMillis() - closedAt) < 5000L) {
                return
            }
        }
        val order = ArrayList<String?>()
        for (p in
            recSp!!
                .getString("order", "")!!
                .split((",").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()) {
            if (!p.isEmpty() && p != pkg) order.add(p)
        }
        order.add(0, pkg)
        while (order.size > 12) order.removeAt(order.size - 1)
        recSp
            .edit()!!
            .putString("order", TextUtils.join(",", order))!!
            .remove("closed_" + pkg)!!
            .apply()

        // 2. Also keep SharedPreferences("clean") "recent" in sync for Control Panel memory clean
        val cleanSp = c.getSharedPreferences("clean", Context.MODE_PRIVATE)
        val cleanList =
            ArrayList<String?>(
                Arrays.asList<String?>(
                    *cleanSp!!
                        .getString("recent", "")!!
                        .split((",").toRegex())
                        .dropLastWhile({ it.isEmpty() })
                        .toTypedArray()
                )
            )
        cleanList.remove(pkg)
        cleanList.remove("")
        cleanList.add(0, pkg)
        while (cleanList.size > 12) cleanList.removeAt(cleanList.size - 1)
        cleanSp.edit()!!.putString("recent", TextUtils.join(",", cleanList))!!.apply()
    }

    private fun isLaunchableApp(c: Context?, pkg: String?): Boolean {
        try {
            val pm = c!!.getPackageManager()
            if (pm!!.getLeanbackLaunchIntentForPackage(pkg!!) != null) return true
            if (pm.getLaunchIntentForPackage(pkg) != null) return true
        } catch (ignored: Exception) {}

        return false
    }

    private fun getRecentPackages(c: Context, maxCount: Int): List<String?> {
        val result = LinkedHashSet<String?>()
        val myPkg = c.getPackageName()
        val recSp = c.getSharedPreferences("recents", Context.MODE_PRIVATE)

        // 1. Saved recents order (from Accessibility window tracking + launcher launches)
        val savedOrder = recSp!!.getString("order", "")
        if (!savedOrder!!.isEmpty()) {
            for (pkg in
                savedOrder.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
                if (pkg.isEmpty() || pkg == myPkg) continue
                if (isLaunchableApp(c, pkg)) {
                    result.add(pkg)
                    if (result.size >= maxCount) return ArrayList<String?>(result)
                }
            }
        }

        // 2. Saved "clean" recent list from MainActivity
        val cleanOrder =
            c.getSharedPreferences("clean", Context.MODE_PRIVATE)!!.getString("recent", "")
        if (!cleanOrder!!.isEmpty()) {
            for (pkg in
                cleanOrder.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
                if (pkg.isEmpty() || pkg == myPkg) continue
                val closedAt = recSp.getLong("closed_" + pkg, 0L)
                if (closedAt > 0) continue
                if (isLaunchableApp(c, pkg)) {
                    result.add(pkg)
                    if (result.size >= maxCount) return ArrayList<String?>(result)
                }
            }
        }

        // 3. UsageStatsManager (matches I4.M in tvOS_2.0.3-standard-release)
        try {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager?
            if (usm != null) {
                val now = System.currentTimeMillis()
                val weekAgo = now - 604800000L
                val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, weekAgo, now)
                if (stats != null && !stats.isEmpty()) {
                    val valid = ArrayList<UsageStats?>()
                    for (us in stats) {
                        if (us!!.getLastTimeUsed() <= 0 || us.getTotalTimeInForeground() <= 0)
                            continue
                        val pkg = us.getPackageName()
                        if (pkg == null || pkg == myPkg) continue
                        val closedAt = recSp.getLong("closed_" + pkg, 0L)
                        if (us.getLastTimeUsed() <= closedAt) continue
                        valid.add(us)
                    }
                    Collections.sort<UsageStats?>(
                        valid,
                        { a, b ->
                            java.lang.Long.compare(b!!.getLastTimeUsed(), a!!.getLastTimeUsed())
                        },
                    )
                    for (us in valid) {
                        val pkg = us!!.getPackageName()
                        if (isLaunchableApp(c, pkg)) {
                            result.add(pkg)
                            if (result.size >= maxCount) break
                        }
                    }
                }
            }
        } catch (ignored: Exception) {}

        return ArrayList<String?>(result)
    }

    /**
     * Returns all recent launchable app packages currently tracked across recents order, clean
     * history, and UsageStatsManager so memory cleanup stops and syncs them all.
     */
    fun getRecentPackagesForCleanup(c: Context?): List<String?> {
        if (c == null) return emptyList<String?>()
        return getRecentPackages(c, 50)
    }

    /**
     * Synchronizes Recent Apps storage after a memory cleanup so cleaned apps immediately disappear
     * from [RecentAppsOverlay], while preserving `keepForegroundPkg` (when cleaning from the
     * system-wide Control Panel overlay over another running app).
     */
    fun markPackagesCleaned(
        c: Context?,
        cleanedPkgs: Collection<String?>?,
        keepForegroundPkg: String?,
    ) {
        if (c == null) return
        val now = System.currentTimeMillis()
        val keep =
            if ((keepForegroundPkg != null && !keepForegroundPkg.trim({ it <= ' ' }).isEmpty()))
                keepForegroundPkg.trim({ it <= ' ' })
            else null
        val myPkg = c.getPackageName()

        val recSp = c.getSharedPreferences("recents", Context.MODE_PRIVATE)
        val recEd = recSp!!.edit()

        val toClose = java.util.LinkedHashSet<String?>()
        if (cleanedPkgs != null) {
            for (p in cleanedPkgs) {
                if (p == null) continue
                val trimmed = p.trim({ it <= ' ' })
                if (!trimmed.isEmpty() && trimmed != myPkg && trimmed != keep) {
                    toClose.add(trimmed)
                }
            }
        }
        // Also close any residual packages currently in recents.order or clean.recent except
        // keepForegroundPkg
        for (p in
            recSp
                .getString("order", "")!!
                .split((",").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()) {
            val trimmed = p.trim({ it <= ' ' })
            if (!trimmed.isEmpty() && trimmed != myPkg && trimmed != keep) {
                toClose.add(trimmed)
            }
        }
        val cleanSp = c.getSharedPreferences("clean", Context.MODE_PRIVATE)
        for (p in
            cleanSp!!
                .getString("recent", "")!!
                .split((",").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()) {
            val trimmed = p.trim({ it <= ' ' })
            if (!trimmed.isEmpty() && trimmed != myPkg && trimmed != keep) {
                toClose.add(trimmed)
            }
        }

        for (pkg in toClose) {
            recEd!!.putLong("closed_" + pkg!!, now)
        }

        if (keep != null && keep != myPkg && isLaunchableApp(c, keep)) {
            recEd!!.putString("order", keep)
            recEd.remove("closed_" + keep)
            cleanSp.edit()!!.putString("recent", keep)!!.apply()
        } else {
            recEd!!.putString("order", "")
            cleanSp.edit()!!.remove("recent")!!.apply()
        }
        recEd.apply()
    }

    private fun resolveRecentItems(c: Context, maxCount: Int): List<RecentAppItem?> {
        val items = ArrayList<RecentAppItem?>()
        val pm = c.getPackageManager()
        for (pkg in getRecentPackages(c, maxCount)) {
            val item = resolvePackage(c, pm, pkg)
            if (item != null) items.add(item)
        }
        return items
    }

    private fun resolvePackage(c: Context?, pm: PackageManager?, pkg: String?): RecentAppItem? {
        try {
            val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
            for (cat in cats) {
                val q = Intent(Intent.ACTION_MAIN).addCategory(cat).setPackage(pkg)
                val list = pm!!.queryIntentActivities(q, 0)
                if (list != null && !list.isEmpty()) {
                    val ri = list.get(0)
                    val ai = ri!!.activityInfo
                    if (ai == null) continue
                    val item = RecentAppItem()
                    item.pkg = pkg
                    item.component = ComponentName(pkg!!, ai.name)
                    item.key = item.component!!.flattenToShortString()
                    val defaultLabel =
                        if (MainActivity.TV_SETTINGS == pkg)
                            I18n.resourceString(c, R.string.text_settings)
                        else (ri.loadLabel(pm)).toString()
                    item.label = MainActivity.getCustomAppName(c, item.key, pkg, defaultLabel)
                    if (
                        MainActivity.TV_SETTINGS == pkg &&
                            !MainActivity.hasCustomAppName(c, item.key, pkg)
                    ) {
                        item.label =
                            MainActivity.getCustomAppName(
                                c,
                                MainActivity.SETTINGS_KEY,
                                pkg,
                                item.label,
                            )
                    }
                    var banner = ai.loadBanner(pm)
                    if (banner == null && ai.applicationInfo != null) {
                        banner = ai.applicationInfo!!.loadBanner(pm)
                    }
                    item.banner = banner
                    item.icon = ri.loadIcon(pm)
                    return item
                }
            }
        } catch (ignored: Exception) {}

        return null
    }

    private fun getOverlayGlassBitmap(c: Context?, screenW: Int, screenH: Int): Bitmap? {
        try {
            if (
                (MainActivity.activeInstance != null &&
                    MainActivity.activeInstance!!.resumed &&
                    MainActivity.activeInstance!!.root != null)
            ) {
                val w = Math.max(1, screenW / 4)
                val h = Math.max(1, screenH / 4)
                val snap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val cv = Canvas(snap)
                cv.scale(w / screenW.toFloat(), h / screenH.toFloat())
                MainActivity.activeInstance!!.root!!.draw(cv)
                val blurred = Ui.blur(snap, w / 2, h / 2, 4, 3)
                snap.recycle()
                if (blurred != null) {
                    if (activeOwnedBackdrop != null && !activeOwnedBackdrop!!.isRecycled()) {
                        activeOwnedBackdrop!!.recycle()
                    }
                    activeOwnedBackdrop = blurred
                    return blurred
                }
            }
        } catch (ignored: Throwable) {}

        if (cachedSceneBlur != null && !cachedSceneBlur!!.isRecycled()) {
            return cachedSceneBlur
        }
        try {
            val w = Math.max(1, screenW / 4)
            val h = Math.max(1, screenH / 4)
            val ids = Scenes.getEnabledSceneIds(c)
            val bgAsset =
                if ((ids != null && !ids.isEmpty())) Scenes.byId(ids.get(0))!!.bgAsset
                else "backgrounds/scene-night.jpg"
            val raw = Scenes.loadAssetBitmap(c, bgAsset, w, h)
            if (raw != null) {
                cachedSceneBlur = Ui.blur(raw, w / 2, h / 2, 4, 3)
                raw.recycle()
                return cachedSceneBlur
            }
        } catch (ignored: Throwable) {}

        return null
    }

    private fun showWindowOverlay(svcCtx: Context) {
        val wm = svcCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
        if (wm == null) return

        val screen = Ui.screen(svcCtx)
        val screenW = screen.x
        val screenH = screen.y
        val unit = Ui.unit(svcCtx)

        val layer = buildRecentsLayer(svcCtx, screenW, screenH, unit)

        val wlp =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                (WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_BLUR_BEHIND),
                PixelFormat.TRANSLUCENT,
            )
        wlp.gravity = Gravity.CENTER
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                wlp.setBlurBehindRadius(dp(unit, 32f))
            } catch (ignored: Throwable) {}
        }

        OverlayTree.install(layer)
        wm.addView(layer, wlp)
        activeWm = wm
        activeRoot = layer
        animateEntrance(unit)
    }

    fun showInActivity(act: MainActivity?) {
        if (act == null || act.root == null) return
        dismiss()
        val layer = buildRecentsLayer(act, act.screenW, act.screenH, act.unit)
        act.root!!.addView(
            layer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        activeWm = null
        activeRoot = layer
        animateEntrance(act.unit)
    }

    private fun buildRecentsLayer(
        c: Context?,
        screenW: Int,
        screenH: Int,
        unit: Float,
    ): FrameLayout {
        val root =
            object : FrameLayout(c!!) {
                public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                    MainActivity.navSound(c, ev!!)
                    val k = ev.getKeyCode()
                    val down = ev.getAction() == KeyEvent.ACTION_DOWN
                    if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                        if (!down) dismiss()
                        return true
                    }
                    return super.dispatchKeyEvent(ev)
                }
            }
        root.setClickable(true)
        root.setClipChildren(false)
        root.setClipToPadding(false)
        root.setOnClickListener({ v -> dismiss() })

        // 1. Liquid Glass Blurred Backdrop
        val glassBmp = getOverlayGlassBitmap(c, screenW, screenH)
        if (glassBmp != null) {
            val backdrop = ImageView(c)
            backdrop.setScaleType(ImageView.ScaleType.FIT_XY)
            backdrop.setImageBitmap(glassBmp)
            backdrop.setAlpha(0.88f)
            root.addView(
                backdrop,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        val scrim = View(c)
        scrim.setBackgroundColor(-0x6c000000)
        root.addView(
            scrim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val glassBackdrop =
            MainActivity.LiquidGlass.Backdrop {
                if (
                    (MainActivity.activeInstance != null &&
                        MainActivity.activeInstance!!.glassSource != null &&
                        MainActivity.activeInstance!!.glassSource!!.get() != null)
                ) {
                    return@Backdrop MainActivity.activeInstance!!.glassSource!!.get()!!
                }
                glassBmp
            }

        // 2. Top-Left Title: "Recent Apps"
        val title = TextView(c)
        title.setText(I18n.resourceString(c, R.string.text_recent_apps))
        title.setTextColor(-0x19000001)
        title.setTypeface(Ui.font(c, "semibold"))
        Ui.textSize(title, 20f)
        val tlp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            )
        tlp.topMargin = dp(unit, 34f)
        tlp.leftMargin = dp(unit, 55f)
        root.addView(title, tlp)

        // 2b. Secure ADB Mode warning overlay (Recent Apps clearing requires Persistent ADB Mode)
        if (LocalAdb.getAdbMode(c) == LocalAdb.ADB_MODE_SECURE_CLOSE) {
            val card = LinearLayout(c)
            card.setOrientation(LinearLayout.VERTICAL)
            card.setGravity(Gravity.CENTER_HORIZONTAL)
            card.setClickable(true)
            card.setClipChildren(false)
            card.setClipToPadding(false)
            val cardGlass =
                MainActivity.LiquidGlass(
                        dp(unit, 28f).toFloat(),
                        0x28FFFFFF,
                        glassBackdrop,
                        screenW,
                        screenH,
                        unit,
                    )
                    .adaptive()
                    .darker(0x70)
            cardGlass.lens = dp(unit, 8f).toFloat()
            card.setBackground(cardGlass)
            card.setPadding(dp(unit, 40f), dp(unit, 34f), dp(unit, 40f), dp(unit, 34f))

            val badge = TextView(c)
            badge.setText("\u26A0")
            badge.setTextColor(-0x4cc0)
            badge.setGravity(Gravity.CENTER)
            Ui.textSize(badge, 22f)
            val badgeBg = GradientDrawable()
            badgeBg.setShape(GradientDrawable.OVAL)
            badgeBg.setColor(0x33FF9F0A)
            badgeBg.setStroke(Math.max(1, Math.round(1.5f * unit)), -0x550060f6)
            badge.setBackground(badgeBg)
            val blp = LinearLayout.LayoutParams(dp(unit, 48f), dp(unit, 48f))
            blp.bottomMargin = dp(unit, 16f)
            card.addView(badge, blp)

            val heading = TextView(c)
            heading.setText(I18n.resourceString(c, R.string.text_persistent_adb_mode_required))
            heading.setTextColor(Color.WHITE)
            heading.setTypeface(Ui.font(c, "semibold"))
            Ui.textSize(heading, 20f)
            heading.setGravity(Gravity.CENTER)
            val hdlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            hdlp.bottomMargin = dp(unit, 12f)
            card.addView(heading, hdlp)

            val body = TextView(c)
            body.setText(
                I18n.resourceString(c, R.string.text_recent_apps_manager_cannot_clear_apps_wh)
            )
            body.setTextColor(-0x33000001)
            body.setTypeface(Ui.font(c, "regular"))
            Ui.textSize(body, 14f)
            body.setGravity(Gravity.CENTER)
            body.setLineSpacing(0f, 1.25f)
            val bdLp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            bdLp.bottomMargin = dp(unit, 26f)
            card.addView(body, bdLp)

            val btnRow = LinearLayout(c)
            btnRow.setOrientation(LinearLayout.HORIZONTAL)
            btnRow.setGravity(Gravity.CENTER)
            btnRow.setClipChildren(false)
            btnRow.setClipToPadding(false)

            val openSettingsBtn =
                buildWarningButton(
                    c,
                    I18n.resourceString(c, R.string.text_open_settings),
                    unit,
                    {
                        dismiss()
                        try {
                            val i =
                                Intent(c, SettingsActivity::class.java)
                                    .putExtra("page", "advanced")
                                    .addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    )
                            c.startActivity(i)
                        } catch (ignored: Exception) {}
                    },
                )
            btnRow.addView(
                openSettingsBtn,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )

            val closeBtn =
                buildWarningButton(
                    c,
                    I18n.resourceString(c, R.string.text_close),
                    unit,
                    Runnable({ dismiss() }),
                )
            val cblp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            cblp.leftMargin = dp(unit, 16f)
            btnRow.addView(closeBtn, cblp)

            card.addView(
                btnRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )

            val cardW = Math.min(dp(unit, 620f), Math.round(screenW * 0.68f))
            val clp =
                FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            root.addView(card, clp)

            card.setTranslationY(dp(unit, 24f).toFloat())
            card.animate()!!.translationY(0f).setDuration(260).setInterpolator(ENTER_DECEL).start()
            openSettingsBtn.post(Runnable({ openSettingsBtn.requestFocus() }))
            return root
        }

        // 3. Top-Right RAM Usage Liquid Glass Pill
        val ramPill = LinearLayout(c)
        ramPill.setOrientation(LinearLayout.HORIZONTAL)
        ramPill.setGravity(Gravity.CENTER_VERTICAL)
        val pillH = dp(unit, 40f)
        val pillGlass =
            MainActivity.LiquidGlass(pillH / 2f, 0x28FFFFFF, glassBackdrop, screenW, screenH, unit)
                .adaptive()
                .darker(0x55)
        pillGlass.lens = dp(unit, 6f).toFloat()
        ramPill.setBackground(pillGlass)
        ramPill.setPadding(dp(unit, 16f), 0, dp(unit, 16f), 0)

        val ramText = TextView(c)
        ramText.setTextColor(Color.WHITE)
        ramText.setTypeface(Ui.font(c, "medium"))
        Ui.textSize(ramText, 13f)
        ramPill.addView(
            ramText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val ramTrack = FrameLayout(c)
        val trackBg = GradientDrawable()
        trackBg.setCornerRadius(dp(unit, 3f).toFloat())
        trackBg.setColor(0x4DFFFFFF)
        ramTrack.setBackground(trackBg)

        val ramFill = View(c)
        val fillBg = GradientDrawable()
        fillBg.setCornerRadius(dp(unit, 3f).toFloat())
        fillBg.setColor(Color.WHITE)
        ramFill.setBackground(fillBg)
        ramTrack.addView(ramFill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))

        val rklp = LinearLayout.LayoutParams(dp(unit, 90f), dp(unit, 6f))
        rklp.leftMargin = dp(unit, 12f)
        ramPill.addView(ramTrack, rklp)

        val rplp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                pillH,
                Gravity.TOP or Gravity.END,
            )
        rplp.topMargin = dp(unit, 28f)
        rplp.rightMargin = dp(unit, 55f)
        root.addView(ramPill, rplp)

        activeRamText = ramText
        activeRamTrack = ramTrack
        activeRamFill = ramFill
        updateRamUsage(c)

        // 4. Empty Text ("No recent apps yet")
        val emptyView = TextView(c)
        emptyView.setText(I18n.resourceString(c, R.string.text_no_recent_apps_yet))
        emptyView.setTextColor(-0x4c000001)
        emptyView.setTypeface(Ui.font(c, "medium"))
        Ui.textSize(emptyView, 16f)
        val elp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        root.addView(emptyView, elp)
        activeEmptyView = emptyView

        // 5. HorizontalScrollView + recentsRow
        val scroll =
            object : HorizontalScrollView(c) {
                protected override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect?): Int {
                    return 0 // Disable Android's automatic focus-snap so smoothScrollToCard
                             // controls scrolling
                }
            }
        scroll.setHorizontalScrollBarEnabled(false)
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER)
        scroll.setClipChildren(false)
        scroll.setClipToPadding(false)

        val row = LinearLayout(c)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setClipChildren(false)
        row.setClipToPadding(false)

        scroll.addView(
            row,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val slp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL,
            )
        root.addView(scroll, slp)

        activeScroll = scroll
        activeRow = row

        // 6. Bottom Hint ("Press ▲ on an app to close it")
        val hintView = TextView(c)
        hintView.setText(I18n.resourceString(c, R.string.text_press_on_an_app_to_close_it))
        hintView.setTextColor(-0x66000001)
        hintView.setTypeface(Ui.font(c, "medium"))
        Ui.textSize(hintView, 13f)
        val hlp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            )
        hlp.bottomMargin = dp(unit, 40f)
        root.addView(hintView, hlp)
        activeHintView = hintView

        // 7. Populate Recent App Cards + Close All button
        val cardW = Math.round(screenW * 0.44f)
        val cardH = cardW * 9 / 16
        val sidePad = (screenW - cardW) / 2
        scroll.setPadding(sidePad, 0, sidePad, 0)
        val vPad = dp(unit, 72f)
        row.setPadding(0, vPad, 0, vPad)

        val items = resolveRecentItems(c, 12)
        for (item in items) {
            val card = buildRecentCard(c, item, cardW, cardH, screenW, screenH, unit)
            row.addView(card)
        }

        if (!items.isEmpty()) {
            val closeAllBtn = buildCloseAllButton(c, cardW, screenH, unit)
            row.addView(closeAllBtn)
        }

        val empty = items.isEmpty()
        emptyView.setVisibility(if (empty) View.VISIBLE else View.GONE)
        hintView.setVisibility(if (empty) View.GONE else View.VISIBLE)

        return root
    }

    private fun buildRecentCard(
        c: Context?,
        item: RecentAppItem?,
        cardW: Int,
        cardH: Int,
        screenW: Int,
        screenH: Int,
        unit: Float,
    ): View {

        val badge = renderCardBitmap(c, item!!, dp(unit, 80f), dp(unit, 48f))
        val container =
            RecentTile(
                c!!,
                item.label!!,
                badge!!,
                renderCardBitmap(c, item, 480, 270)!!,
                cardW,
                cardH,
            )
        container.setTag(item)

        val clp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        clp.setMarginEnd(Math.round(cardW * -0.06f))
        container.setLayoutParams(clp)

        container.setOnFocusChangeListener({ v, hasFocus ->
            if (hasFocus) {
                updateDeckFocus(v, cardW, unit)
            }
        })

        container.setOnClickListener({ v ->
            dismiss()
            launchRecentApp(c, item)
        })

        container.setOnKeyListener({ v, keyCode, ev ->
            if (ev!!.getAction() != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (activeRow == null) return@setOnKeyListener false
            val idx = activeRow!!.indexOfChild(v)
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                val nextIdx = idx + (if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                if (nextIdx >= 0 && nextIdx < activeRow!!.getChildCount()) {
                    activeRow!!.getChildAt(nextIdx)!!.requestFocus()
                }
                return@setOnKeyListener true
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                closeSingleCard(c, v, cardW, screenH, unit, true)
                return@setOnKeyListener true
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                return@setOnKeyListener true
            }
            false
        })

        return container
    }

    private fun buildCloseAllButton(c: Context?, cardW: Int, screenH: Int, unit: Float): View {
        val btn = OverlayUi.closeAll(c!!)
        val blp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        blp.topMargin = dp(unit, 38f)
        blp.setMarginStart(Math.round(cardW * 0.06f) + dp(unit, 40f))
        btn.setLayoutParams(blp)

        btn.setOnFocusChangeListener({ v, hasFocus ->
            v!!
                .animate()!!
                .scaleX(if (hasFocus) 1.12f else 1f)
                .scaleY(if (hasFocus) 1.12f else 1f)
                .alpha(if (hasFocus) 1f else 0.7f)
                .setDuration(220)
                .start()
            if (hasFocus) {
                updateDeckFocus(v, cardW, unit)
            }
        })

        btn.setOnKeyListener({ v, keyCode, ev ->
            if (ev!!.getAction() != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && activeRow != null) {
                val idx = activeRow!!.indexOfChild(v)
                if (idx > 0) activeRow!!.getChildAt(idx - 1)!!.requestFocus()
                return@setOnKeyListener true
            }
            if (
                (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                    keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                    keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
            ) {
                return@setOnKeyListener true
            }
            false
        })

        btn.setOnClickListener({ v -> closeAllCards(c, cardW, screenH, unit) })
        return btn
    }

    /**
     * Exact tvOS App Switcher stacked-deck focus animation from Lm2 in tvOS_2.0.3-standard-release.
     */
    private fun updateDeckFocus(focusedView: View?, cardW: Int, unit: Float) {
        if (activeRow == null) return
        val focusedIdx = activeRow!!.indexOfChild(focusedView)
        if (focusedIdx < 0) return
        val negOverlap = (-cardW) * -0.06f // +0.06 * cardW

        val count = activeRow!!.getChildCount()
        val isCloseAll = !(focusedView!!.getTag() is RecentAppItem)
        // When Close All is focused, keep the app card deck anchored at the last app card
        // so cards stay on the left and swipe left with the scroll view instead of sliding behind
        // Close All.
        val deckAnchorIdx = if (isCloseAll) Math.max(0, count - 2) else focusedIdx

        for (i in 0 until count) {
            val child = activeRow!!.getChildAt(i)
            if (!(child!!.getTag() is RecentAppItem)) {
                // Ensure Close All button glides back to translationX = 0f after a card is removed
                child
                    .animate()!!
                    .translationX(0f)
                    .setDuration(380)
                    .setInterpolator(SCROLL_EASE)
                    .start()
                continue
            }
            val rel = i - deckAnchorIdx
            val dist = Math.abs(rel)
            val headerAlpha = if ((!isCloseAll && dist == 0)) 1f else 0f
            var transX = 0f
            if (rel < 0) {
                val d = dist.toFloat()
                val shift = (0.12f * d + 0.25f) * cardW
                transX = (cardW + negOverlap) * d - shift
            }
            val zDp = if ((!isCloseAll && dist == 0)) 40 else (20 - Math.min(9, dist) * 2)
            child.setTranslationZ(zDp * unit)
            child
                .animate()!!
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .translationX(transX)
                .setDuration(380)
                .setInterpolator(SCROLL_EASE)
                .start()

            if (child is RecentTile) {
                (child as RecentTile).showLabel = headerAlpha > 0f
            }
        }
        smoothScrollToCard(focusedView, focusedIdx, cardW, unit)
    }

    private fun smoothScrollToCard(card: View?, focusedIdx: Int, cardW: Int, unit: Float) {
        if (activeScroll == null || card == null || focusedIdx < 0) return
        val step = cardW + Math.round(cardW * -0.06f)
        val targetX: Int
        if (card.getTag() is RecentAppItem) {
            targetX = Math.max(0, focusedIdx * step)
        } else {
            val btnLeft = focusedIdx * step + Math.round(cardW * 0.06f) + dp(unit, 40f)
            val btnW = if (card.getWidth() > 0) card.getWidth() else dp(unit, 84f)
            val scrollW =
                if (activeScroll!!.getWidth() > 0) activeScroll!!.getWidth()
                else (cardW + activeScroll!!.getPaddingLeft() * 2)
            targetX =
                Math.max(0, btnLeft + btnW / 2 - scrollW / 2 + activeScroll!!.getPaddingLeft())
        }
        if (scrollAnimator != null) {
            scrollAnimator!!.cancel()
            scrollAnimator = null
        }
        if (Math.abs(targetX - currentScrollX) <= 1) {
            currentScrollX = targetX
            activeScroll!!.scrollTo(targetX, 0)
            return
        }
        activeScroll!!.scrollTo(currentScrollX, 0)
        scrollAnimator = ObjectAnimator.ofInt(activeScroll, "scrollX", currentScrollX, targetX)
        scrollAnimator!!.addUpdateListener({ anim ->
            val `val` = anim.getAnimatedValue()
            if (`val` is Int) currentScrollX = (`val` as Int?)!!
        })
        scrollAnimator!!.setDuration(380)
        scrollAnimator!!.setInterpolator(SCROLL_EASE)
        scrollAnimator!!.start()
    }

    private fun closeSingleCard(
        c: Context?,
        cardView: View?,
        cardW: Int,
        screenH: Int,
        unit: Float,
        refocusAfter: Boolean,
        killNow: Boolean = true,
    ) {
        if (activeRow == null || !(cardView!!.getTag() is RecentAppItem)) return
        val item = cardView.getTag() as RecentAppItem?
        cardView.setTag(null)
        val idx = activeRow!!.indexOfChild(cardView)
        val step = cardW + Math.round(cardW * -0.06f)

        cardView
            .animate()!!
            .translationY(-screenH * 0.62f)
            .alpha(0f)
            .setStartDelay(0)
            .setDuration(250)
            .setInterpolator(AccelerateInterpolator(1.35f))
            .withEndAction({
                if (activeRow == null) return@withEndAction
                // Prevent Android ViewGroup from auto-jumping focus to child 0 during removeView
                activeRow!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
                activeRow!!.removeView(cardView)
                activeRow!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)

                var lastAppIdx = -1
                for (i in 0 until activeRow!!.getChildCount()) {
                    if (activeRow!!.getChildAt(i)!!.getTag() is RecentAppItem) {
                        lastAppIdx = i
                    }
                }
                if (lastAppIdx < 0) {
                    activeRow!!.removeAllViews()
                    if (activeHintView != null) {
                        activeHintView!!.setVisibility(View.GONE)
                    }
                    if (activeEmptyView != null) {
                        activeEmptyView!!.setAlpha(0f)
                        activeEmptyView!!.setVisibility(View.VISIBLE)
                        activeEmptyView!!.animate()!!.alpha(1f).setDuration(200).start()
                    }
                    if (activeRoot != null) {
                        activeRoot!!.setFocusable(true)
                        activeRoot!!.requestFocus()
                    }
                    val appCtx = c!!.getApplicationContext()
                    MAIN.postDelayed({ dismissAndReturnHome(appCtx) }, 1500L)
                    return@withEndAction
                }
                if (refocusAfter) {
                    // Only offset shifted siblings when removing a left/middle card (idx <=
                    // lastAppIdx);
                    // removing the rightmost card snaps scrollX to the new deck end and offsets
                    // preceding cards by -deltaScroll so they glide smoothly left without layout
                    // clamping.
                    if (idx <= lastAppIdx) {
                        for (i in idx until activeRow!!.getChildCount()) {
                            val shifted = activeRow!!.getChildAt(i)
                            shifted!!.animate()!!.cancel()
                            shifted.setTranslationX(shifted.getTranslationX() + step)
                        }
                    } else {
                        val newScrollX = Math.max(0, lastAppIdx * step)
                        val deltaScroll = currentScrollX - newScrollX
                        if (scrollAnimator != null) {
                            scrollAnimator!!.cancel()
                            scrollAnimator = null
                        }
                        currentScrollX = newScrollX
                        if (activeScroll != null) {
                            activeScroll!!.scrollTo(newScrollX, 0)
                        }
                        for (i in 0..lastAppIdx) {
                            val prevCard = activeRow!!.getChildAt(i)
                            prevCard!!.animate()!!.cancel()
                            prevCard.setTranslationX(prevCard.getTranslationX() - deltaScroll)
                        }
                    }
                    val nextIdx = Math.min(idx, lastAppIdx)
                    val nextChild = activeRow!!.getChildAt(nextIdx)
                    if (nextChild != null) {
                        nextChild.requestFocus()
                        updateDeckFocus(nextChild, cardW, unit)
                    }
                }
            })
            .start()

        if (killNow) {
            removeAndKillApp(c, item!!.pkg, true)
            MAIN.postDelayed(
                {
                    updateRamUsage(c)
                    notifyHomeMemoryViews()
                },
                600,
            )
        }
    }

    private fun notifyHomeMemoryViews() {
        try {
            if (MainActivity.activeInstance != null) {
                MainActivity.activeInstance!!.updateMemoryBar()
            }
        } catch (ignored: Throwable) {}

        try {
            HomeDashboard.notifyMemoryCleaned()
        } catch (ignored: Throwable) {}
    }

    private fun closeAllCards(c: Context?, cardW: Int, screenH: Int, unit: Float) {
        if (activeRow == null) return
        val total = activeRow!!.getChildCount()
        val lastAppIdx = total - 2
        val allPkgs = ArrayList<String?>()
        for (i in lastAppIdx downTo 0) {
            val child = activeRow!!.getChildAt(i)
            if (child!!.getTag() is RecentAppItem) {
                val pkg = (child.getTag() as RecentAppItem).pkg
                allPkgs.add(pkg)
                removeAndKillApp(c, pkg, false)
            }
            val delay = (lastAppIdx - i).toLong() * 70L
            MAIN.postDelayed(
                { closeSingleCard(c, child, cardW, screenH, unit, false, false) },
                delay,
            )
        }
        if (!allPkgs.isEmpty()) {
            LocalAdb.forceStopPackagesAsync(c, allPkgs)
            MAIN.postDelayed(
                {
                    updateRamUsage(c)
                    notifyHomeMemoryViews()
                },
                600,
            )
        } else {
            val appCtx = c!!.getApplicationContext()
            MAIN.postDelayed({ dismissAndReturnHome(appCtx) }, 1500L)
        }
    }

    private fun dismissAndReturnHome(c: Context?) {
        dismiss()
        if (c == null) return
        if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
            return
        }
        try {
            val home =
                Intent(c, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(
                        (Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
            c.startActivity(home)
        } catch (ignored: Exception) {}
    }

    private fun removeAndKillApp(c: Context?, pkg: String?, adbForceStop: Boolean) {
        if (pkg == null || pkg.isEmpty()) return
        val now = System.currentTimeMillis()

        val recSp = c!!.getSharedPreferences("recents", Context.MODE_PRIVATE)
        val order = ArrayList<String?>()
        for (p in
            recSp!!
                .getString("order", "")!!
                .split((",").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()) {
            if (!p.isEmpty() && p != pkg) order.add(p)
        }
        recSp
            .edit()!!
            .putString("order", TextUtils.join(",", order))!!
            .putLong("closed_" + pkg, now)!!
            .apply()

        val cleanSp = c.getSharedPreferences("clean", Context.MODE_PRIVATE)
        val cleanList =
            ArrayList<String?>(
                Arrays.asList<String?>(
                    *cleanSp!!
                        .getString("recent", "")!!
                        .split((",").toRegex())
                        .dropLastWhile({ it.isEmpty() })
                        .toTypedArray()
                )
            )
        cleanList.remove(pkg)
        cleanList.remove("")
        cleanSp.edit()!!.putString("recent", TextUtils.join(",", cleanList))!!.apply()

        try {
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager?
            if (am != null) {
                am.killBackgroundProcesses(pkg)
            }
        } catch (ignored: Exception) {}

        if (adbForceStop) {
            LocalAdb.forceStopPackagesAsync(c, listOf<String?>(pkg))
        }
    }

    private fun launchRecentApp(c: Context?, item: RecentAppItem?) {
        if (item == null || item.pkg == null) return
        PinLock.guardAppLaunch(
            c,
            item.pkg,
            item.label,
            {
                recordAppUsed(c, item.pkg, true)
                val pm = c!!.getPackageManager()
                var launch = pm!!.getLeanbackLaunchIntentForPackage(item.pkg!!)
                if (launch == null) launch = pm.getLaunchIntentForPackage(item.pkg!!)
                if (launch == null && item.component != null) {
                    launch =
                        Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                            .setComponent(item.component)
                }
                if (launch != null) {
                    launch.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                    )
                    try {
                        c.startActivity(launch)
                    } catch (ignored: Exception) {}
                }
            },
        )
    }

    private fun updateRamUsage(c: Context?) {
        if (activeRamText == null || activeRamTrack == null || activeRamFill == null) return
        try {
            val am = c!!.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager?
            if (am == null) return
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val usedBytes = Math.max(0L, mi.totalMem - mi.availMem)
            val gb = 1073741824.0
            val usedStr = String.format(Locale.US, "%.1f GB", usedBytes / gb)
            val totalStr = String.format(Locale.US, "%.1f GB", mi.totalMem / gb)
            activeRamText!!.setText(
                I18n.resourceString(c, R.string.text_ram_s_used_of_s, usedStr, totalStr)
            )
            activeRamTrack!!.post({
                if (activeRamTrack == null || activeRamFill == null) return@post
                val w = activeRamTrack!!.getWidth()
                var frac = if (mi.totalMem > 0) usedBytes.toFloat() / mi.totalMem.toFloat() else 0f
                frac = Math.max(0f, Math.min(1f, frac))
                val lp = activeRamFill!!.getLayoutParams()
                lp!!.width = Math.round(w * frac)
                activeRamFill!!.setLayoutParams(lp)
            })
        } catch (ignored: Exception) {}
    }

    private fun animateEntrance(unit: Float) {
        if (activeRoot == null) return
        currentScrollX = 0
        if (activeScroll != null) activeScroll!!.scrollTo(0, 0)
        activeRoot!!.setAlpha(0f)
        activeRoot!!.animate()!!.alpha(1f).setDuration(220).setInterpolator(SCROLL_EASE).start()
        if (activeRow != null) {
            val count = activeRow!!.getChildCount()
            for (i in 0 until count) {
                val child = activeRow!!.getChildAt(i)
                child!!.setTranslationY(dp(unit, 70f).toFloat())
                child
                    .animate()!!
                    .translationY(0f)
                    .setStartDelay(i * 35L)
                    .setDuration(420)
                    .setInterpolator(ENTER_DECEL)
                    .start()
            }
            if (count > 0) {
                activeRow!!.post({
                    if (activeRow != null && activeRow!!.getChildCount() > 0) {
                        activeRow!!.getChildAt(0)!!.requestFocus()
                    }
                })
            }
        }
    }

    private fun renderCardBitmap(c: Context?, item: RecentAppItem, w: Int, h: Int): Bitmap? {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)

        // 0. User-configured custom app icon (synchronized with Home / Dock / All Apps)
        if (CustomMedia.hasCustomAppIcon(c, item.key, item.pkg)) {
            val custom = CustomMedia.getCustomAppIcon(c, item.key, item.pkg)
            if (custom != null && !custom.isRecycled()) {
                val edgeCol = sampleCustomIconEdgeColor(custom)
                cv.drawColor(edgeCol)
                val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val aspect = custom.getWidth().toFloat() / Math.max(1, custom.getHeight())
                if (aspect > 1.25f) {
                    val scale =
                        Math.max(w.toFloat() / custom.getWidth(), h.toFloat() / custom.getHeight())
                    val sw = custom.getWidth() * scale
                    val sh = custom.getHeight() * scale
                    cv.drawBitmap(
                        custom,
                        null,
                        RectF((w - sw) * 0.5f, (h - sh) * 0.5f, (w + sw) * 0.5f, (h + sh) * 0.5f),
                        p,
                    )
                } else {
                    val s = Math.min(w, h)
                    val dst = Rect((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
                    cv.drawBitmap(custom, null, dst, p)
                }
                return out
            }
        }

        // 1. Check if we have a crisp HD app-logo asset or 16:9 banner
        val logoAsset = LOGO_ASSETS.get(item.pkg)
        if (logoAsset != null) {
            val logo = Scenes.loadAssetBitmap(c, "app-logos/" + logoAsset, 256, 256)
            if (logo != null) {
                val edgeCol = sampleEdgeColor(logo)
                cv.drawColor(edgeCol)
                val s = Math.round(h * 0.65f)
                val dst = Rect((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
                cv.drawBitmap(
                    logo,
                    null,
                    dst,
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
                )
                logo.recycle()
                return out
            }
        }

        if (item.banner != null) {
            drawCenterCropDrawable(cv, item.banner!!, w, h)
            return out
        }

        // 2. Fallback: vivid tvOS gradient in the app's dominant color + centered icon
        val baseCol = dominantColor(item.icon)
        val hsv = FloatArray(3)
        Color.colorToHSV(baseCol, hsv)
        val sat = if (hsv[1] < 0.15f) 0.12f else 0.72f
        val topCol = Color.HSVToColor(floatArrayOf(hsv[0], sat * 0.85f, 0.78f))
        val botCol =
            Color.HSVToColor(floatArrayOf((hsv[0] + 8f) % 360f, Math.min(1f, sat * 1.1f), 0.42f))
        val bgP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        bgP.setShader(
            LinearGradient(0f, 0f, 0f, h.toFloat(), topCol, botCol, Shader.TileMode.CLAMP)
        )
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgP)

        if (item.icon != null) {
            val s = Math.round(h * 0.46f)
            val old = item.icon!!.copyBounds()
            item.icon!!.setBounds((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
            item.icon!!.draw(cv)
            item.icon!!.setBounds(old)
        }
        return out
    }

    private fun drawCenterCropDrawable(cv: Canvas?, d: Drawable, w: Int, h: Int) {
        val dw = if (d.getIntrinsicWidth() > 0) d.getIntrinsicWidth() else 16
        val dh = if (d.getIntrinsicHeight() > 0) d.getIntrinsicHeight() else 9
        val scale = Math.max(w.toFloat() / dw, h.toFloat() / dh)
        val sw = Math.round(dw * scale)
        val sh = Math.round(dh * scale)
        val left = (w - sw) / 2
        val top = (h - sh) / 2
        val old = d.copyBounds()
        d.setBounds(left, top, left + sw, top + sh)
        d.draw(cv!!)
        d.setBounds(old)
    }

    private fun sampleCustomIconEdgeColor(b: Bitmap?): Int {
        if (b == null || b.getWidth() < 4 || b.getHeight() < 4) return -0xe3e3e2
        val w = b.getWidth()
        val h = b.getHeight()
        val pts =
            arrayOf<IntArray?>(
                intArrayOf(2, 2),
                intArrayOf(w - 3, 2),
                intArrayOf(2, h - 3),
                intArrayOf(w - 3, h - 3),
            )
        var r: Long = 0
        var g: Long = 0
        var bl: Long = 0
        var n: Long = 0
        for (pt in pts) {
            val p = b.getPixel(pt!![0], pt[1])
            if (Color.alpha(p) > 200) {
                r += Color.red(p).toLong()
                g += Color.green(p).toLong()
                bl += Color.blue(p).toLong()
                n++
            }
        }
        if (n > 0) return Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
        return sampleEdgeColor(b)
    }

    private fun sampleEdgeColor(b: Bitmap?): Int {
        if (b == null || b.getWidth() < 4 || b.getHeight() < 4) return -0xe3e3e2
        val p = b.getPixel(b.getWidth() / 2, 2)
        if (Color.alpha(p) > 200) return p
        return -0xe3e3e2
    }

    private fun dominantColor(d: Drawable?): Int {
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
        return Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
    }

    private fun buildWarningButton(
        c: Context?,
        label: String?,
        unit: Float,
        onClick: Runnable?,
    ): TextView {
        val btn = TextView(c)
        btn.setText(label)
        btn.setGravity(Gravity.CENTER)
        btn.setPadding(dp(unit, 26f), dp(unit, 12f), dp(unit, 26f), dp(unit, 12f))
        btn.setTypeface(Ui.font(c, "semibold"))
        Ui.textSize(btn, 14f)
        btn.setFocusable(true)
        btn.setClickable(true)

        val bg = GradientDrawable()
        bg.setCornerRadius(dp(unit, 22f).toFloat())
        bg.setColor(0x26FFFFFF)
        btn.setBackground(bg)
        btn.setTextColor(-0x19000001)

        btn.setOnFocusChangeListener({ v, hasFocus ->
            bg.setColor(if (hasFocus) Color.WHITE else 0x26FFFFFF)
            btn.setTextColor(if (hasFocus) -0xeeeeef else -0x19000001)
            v!!
                .animate()!!
                .scaleX(if (hasFocus) 1.06f else 1f)
                .scaleY(if (hasFocus) 1.06f else 1f)
                .setDuration(140)
                .start()
        })
        btn.setOnClickListener({ v -> if (onClick != null) onClick.run() })
        return btn
    }

    private fun dp(unit: Float, v: Float): Int {
        return Math.round(v * unit)
    }
}
/** Records an app package as recently opened/used (newest first, up to 12 apps). */
