package com.techgenius.tvoslauncher.home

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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.MainActivity.AppEntry
import com.techgenius.tvoslauncher.MainActivity.Companion.INPUTS_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.LIFT
import com.techgenius.tvoslauncher.MainActivity.Companion.TV_SETTINGS
import com.techgenius.tvoslauncher.MainActivity.Companion.drawGear
import com.techgenius.tvoslauncher.MainActivity.ShelfScrollView
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.openInputs
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.buildRow
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.invalidateSceneGlass
import com.techgenius.tvoslauncher.scene.isClassicBigClockEnabled
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.loadAssetBitmap
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.weather.WeatherView
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

// ---------------------------------------------------------------- layout

internal fun MainActivity.buildChrome() {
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

internal fun MainActivity.invalidateGlass() {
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

/**
 * tvOS-style card: soft vertical gradient with a top sheen and the app's glyph centred.
 * Settings gets the silver card with a drawn gear, like tvOS.
 */
internal fun MainActivity.tvosCard(e: AppEntry): Bitmap? {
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

/** tvOS-style top tab bar: a glass capsule, top centre, with two text tabs. */
internal fun MainActivity.buildSwitcher() {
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

internal fun MainActivity.styleTabs() {
    switcher!!.selectContinue("continue" == shelfMode)
}

internal fun MainActivity.buildClassicShelfOverlays(shelf: FrameLayout?) {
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

internal fun MainActivity.rebuildClassicDashboardBox(shelf: FrameLayout?) {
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

internal fun MainActivity.detachNotificationsPanel() {
    if (activeNotificationsPanel != null) {
        activeNotificationsPanel!!.detach()
        activeNotificationsPanel = null
    }
}

/** Launches the selected app with a fast 60fps zoom-out + screen dim transition. */
internal fun MainActivity.launchAnimated(tile: View?, a: AppEntry) {
    if (INPUTS_KEY == a.key) {
        ControlPanelOverlay.openInputs(this, { showInputs(tile) })
        return
    }
    if (a == null || a.launch == null) return
    PinLock.guardAppLaunch(this, a.pkg, a.label, { performLaunchAnimated(tile, a) })
}

internal fun MainActivity.performLaunchAnimated(tile: View?, a: AppEntry?) {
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

/** Up Next strip: one thumbnail per entry with a progress bar; the current one is lifted. */
internal fun MainActivity.buildStrip(items: List<Suggestions.Item?>?) {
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

/** Ethernet: three solid nodes joined by lines, drawn bolder to match the Wi-Fi weight. */
internal fun MainActivity.drawEthernet(c: Canvas, s: Float, col: Int) {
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

// ---------------------------------------------------------------- helpers

internal fun MainActivity.text(sp: Float, tf: Typeface?, alpha: Float): TextView? {
    val t = TextView(this)
    Ui.textSize(t, sp)
    t.setTypeface(tf)
    t.setTextColor(Color.WHITE)
    t.setAlpha(alpha)
    t.setShadowLayer(10f, 0f, 2f, -0x67000000)
    return t
}
