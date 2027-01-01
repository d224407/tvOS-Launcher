package com.techgenius.tvoslauncher.home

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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SearchOverlayActivity
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.forceStopPackagesAsync
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.dismiss
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.controlpanel.toggle
import com.techgenius.tvoslauncher.home.RecentAppsOverlay.RecentAppItem
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.OverlayTree
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashSet
import java.util.Locale

internal fun RecentAppsOverlay.toggle(c: Context?) {
    if (isShowing) {
        dismiss()
        return
    }
    ControlPanelOverlay.dismiss()
    AllAppsOverlay.dismiss()
    SearchOverlayActivity.dismissActive()
    show(c)
}

internal fun RecentAppsOverlay.show(c: Context?) {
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

internal fun RecentAppsOverlay.dismiss() {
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

internal fun RecentAppsOverlay.clearCaches() {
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

internal fun RecentAppsOverlay.getRecentPackages(c: Context, maxCount: Int): List<String?> {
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
internal fun RecentAppsOverlay.getRecentPackagesForCleanup(c: Context?): List<String?> {
    if (c == null) return emptyList<String?>()
    return getRecentPackages(c, 50)
}

/**
 * Synchronizes Recent Apps storage after a memory cleanup so cleaned apps immediately disappear
 * from [RecentAppsOverlay], while preserving `keepForegroundPkg` (when cleaning from the
 * system-wide Control Panel overlay over another running app).
 */
internal fun RecentAppsOverlay.markPackagesCleaned(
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

internal fun RecentAppsOverlay.resolveRecentItems(c: Context, maxCount: Int): List<RecentAppItem?> {
    val items = ArrayList<RecentAppItem?>()
    val pm = c.getPackageManager()
    for (pkg in getRecentPackages(c, maxCount)) {
        val item = resolvePackage(c, pm, pkg)
        if (item != null) items.add(item)
    }
    return items
}

internal fun RecentAppsOverlay.resolvePackage(c: Context?, pm: PackageManager?, pkg: String?): RecentAppItem? {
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

internal fun RecentAppsOverlay.showWindowOverlay(svcCtx: Context) {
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

internal fun RecentAppsOverlay.showInActivity(act: MainActivity?) {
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

internal fun RecentAppsOverlay.dismissAndReturnHome(c: Context?) {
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

internal fun RecentAppsOverlay.sampleEdgeColor(b: Bitmap?): Int {
    if (b == null || b.getWidth() < 4 || b.getHeight() < 4) return -0xe3e3e2
    val p = b.getPixel(b.getWidth() / 2, 2)
    if (Color.alpha(p) > 200) return p
    return -0xe3e3e2
}

internal fun RecentAppsOverlay.dominantColor(d: Drawable?): Int {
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

internal fun RecentAppsOverlay.isLaunchableApp(c: Context?, pkg: String?): Boolean {
    try {
        val pm = c!!.getPackageManager()
        if (pm!!.getLeanbackLaunchIntentForPackage(pkg!!) != null) return true
        if (pm.getLaunchIntentForPackage(pkg) != null) return true
    } catch (ignored: Exception) {}

    return false
}

internal fun RecentAppsOverlay.removeAndKillApp(c: Context?, pkg: String?, adbForceStop: Boolean) {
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

internal fun RecentAppsOverlay.launchRecentApp(c: Context?, item: RecentAppItem?) {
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

internal fun RecentAppsOverlay.sampleCustomIconEdgeColor(b: Bitmap?): Int {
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

internal fun RecentAppsOverlay.updateRamUsage(c: Context?) {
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
