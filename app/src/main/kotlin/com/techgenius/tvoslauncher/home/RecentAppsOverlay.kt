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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.settings.row
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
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

    internal var activeWm: WindowManager? = null
    internal var activeRoot: FrameLayout? = null
    internal var activeScroll: HorizontalScrollView? = null
    internal var activeRow: LinearLayout? = null
    internal var activeRamText: TextView? = null
    internal var activeRamTrack: View? = null
    internal var activeRamFill: View? = null
    internal var activeEmptyView: View? = null
    internal var activeHintView: View? = null
    internal var scrollAnimator: ObjectAnimator? = null
    internal var currentScrollX: Int = 0
    internal var cachedSceneBlur: Bitmap? = null
    internal var activeOwnedBackdrop: Bitmap? = null

    internal val MAIN = Handler(Looper.getMainLooper())
    internal val SCROLL_EASE = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    internal val ENTER_DECEL = DecelerateInterpolator(1.8f)

    internal val LOGO_ASSETS = HashMap<String?, String?>()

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

    internal class RecentAppItem {
        var key: String? = null
        var pkg: String? = null
        var label: String? = null
        var component: ComponentName? = null
        var banner: Drawable? = null
        var icon: Drawable? = null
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

    internal fun buildRecentsLayer(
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
            LiquidGlass.Backdrop {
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
                LiquidGlass(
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
            LiquidGlass(pillH / 2f, 0x28FFFFFF, glassBackdrop, screenW, screenH, unit)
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

    internal fun dp(unit: Float, v: Float): Int {
        return Math.round(v * unit)
    }
}
/** Records an app package as recently opened/used (newest first, up to 12 apps). */
