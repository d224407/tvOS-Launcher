package com.techgenius.tvoslauncher.home

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SearchOverlayActivity
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.captureLiveScreenBlurAsync
import com.techgenius.tvoslauncher.controlpanel.dismiss
import com.techgenius.tvoslauncher.controlpanel.dismissInputsOverlay
import com.techgenius.tvoslauncher.controlpanel.dismissWeatherOverlay
import com.techgenius.tvoslauncher.controlpanel.getOverlayGlassBitmap
import com.techgenius.tvoslauncher.controlpanel.isBlurryBgMode
import com.techgenius.tvoslauncher.controlpanel.isMediaPlaying
import com.techgenius.tvoslauncher.controlpanel.isMostlyBlack
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.controlpanel.toggle
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.OverlayTree
import com.techgenius.tvoslauncher.ui.OverlayUi
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList

/**
 * System-wide "All Apps" overlay matching the macOS 26 "Applications" 5-column glass card, showing
 * all visible (non-hidden) apps and honoring the Control Panel Transparent/Glass option.
 */
object AllAppsOverlay {

    private val GRID_COLS = 5
    private val MAIN = Handler(Looper.getMainLooper())

    private var activeWm: WindowManager? = null
    private var activeHostView: FrameLayout? = null
    private var activeRoot: FrameLayout? = null
    private val activeCells = ArrayList<View?>()

    val isShowing: Boolean
        get() {
            return activeRoot != null
        }

    fun handleActivityKeyEvent(ev: KeyEvent?): Boolean {
        return activeRoot != null && ev != null && activeRoot!!.dispatchKeyEvent(ev)
    }

    fun toggle(c: Context?) {
        if (isShowing) {
            dismiss()
            return
        }
        ControlPanelOverlay.dismiss()
        ControlPanelOverlay.dismissInputsOverlay()
        ControlPanelOverlay.dismissWeatherOverlay()
        RecentAppsOverlay.dismiss()
        SearchOverlayActivity.dismissActive()
        show(c)
    }

    fun show(c: Context?) {
        if (c == null) return
        dismiss()
        ControlPanelOverlay.dismiss()
        ControlPanelOverlay.dismissInputsOverlay()
        ControlPanelOverlay.dismissWeatherOverlay()
        RecentAppsOverlay.dismiss()
        SearchOverlayActivity.dismissActive()

        val svc = PowerService.instance
        if (svc != null) {
            try {
                showWindowOverlay(svc)
                return
            } catch (ignored: Exception) {
                // Fall back to in-activity / MainActivity launch below
            }
        }
        if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
            val act = MainActivity.activeInstance
            act!!.runOnUiThread({ showInActivity(act) })
            return
        }
        val i =
            Intent(c, MainActivity::class.java)
                .putExtra("panel", "all_apps")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            c.startActivity(i)
        } catch (ignored: Exception) {}
    }

    fun showInActivity(act: MainActivity?) {
        if (act == null || act.root == null) return
        dismiss()
        ControlPanelOverlay.dismiss()
        ControlPanelOverlay.dismissInputsOverlay()
        ControlPanelOverlay.dismissWeatherOverlay()
        RecentAppsOverlay.dismiss()

        val screen = Ui.screen(act)
        val screenW = screen.x
        val screenH = screen.y
        val u = if (act.unit > 0) act.unit else Ui.unit(act)
        val blurryMode = ControlPanelOverlay.isBlurryBgMode(act)

        val layer = createLayer(act, false)
        val shade = View(act)
        shade.setBackgroundColor(if (blurryMode) 0x66000000 else 0x36000000)
        layer.addView(
            shade,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val glassBackdrop =
            LiquidGlass.Backdrop {
                if ((blurryMode && act.glassSource != null)) act.glassSource.get() else null
            }

        val cells = ArrayList<View?>()
        val card = buildCard(act, screenW, screenH, u, blurryMode, glassBackdrop, cells)
        layer.addView(card, card.getLayoutParams())
        I18n.keepLtr(act, layer)

        act.root!!.addView(
            layer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        activeHostView = act.root
        activeWm = null
        activeRoot = layer
        activeCells.clear()
        activeCells.addAll(cells)

        animateOpen(layer, card, u, cells, null)
    }

    fun dismiss() {
        val root = activeRoot
        if (root == null) return
        val wm = activeWm
        val hostView = activeHostView
        activeRoot = null
        activeWm = null
        activeHostView = null
        activeCells.clear()
        try {
            if (wm != null) {
                wm.removeViewImmediate(root)
            } else if (hostView != null) {
                hostView.removeView(root)
            }
        } catch (ignored: Exception) {}

        MainActivity.releaseOverlayTreeResources(root)
    }

    private fun showWindowOverlay(svcCtx: Context) {
        val wm = svcCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
        if (wm == null) return

        val screen = Ui.screen(svcCtx)
        val screenW = screen.x
        val screenH = screen.y
        val u = Ui.unit(svcCtx)
        val blurryMode = ControlPanelOverlay.isBlurryBgMode(svcCtx)

        val layer = createLayer(svcCtx, true)
        val liveBlurHolder =
            arrayOf<Bitmap?>(
                if (blurryMode) ControlPanelOverlay.getOverlayGlassBitmap(svcCtx, screenW, screenH)
                else null
            )
        val videoPlaying = liveBlurHolder[0] == null && ControlPanelOverlay.isMediaPlaying(svcCtx)

        val blurBg: ImageView?
        if (blurryMode && !videoPlaying) {
            blurBg = ImageView(svcCtx)
            blurBg.setScaleType(ImageView.ScaleType.FIT_XY)
            if (liveBlurHolder[0] != null) {
                blurBg.setImageBitmap(liveBlurHolder[0])
            } else {
                blurBg.setBackgroundColor(0x780B0D14)
            }
            blurBg.setColorFilter(0x74000000, PorterDuff.Mode.SRC_OVER)
            layer.addView(
                blurBg,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        } else if (blurryMode) {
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
                if (!blurryMode) return@Backdrop null
                if (liveBlurHolder[0] != null && !liveBlurHolder[0]!!.isRecycled()) {
                    return@Backdrop liveBlurHolder[0]
                }
                if (
                    (MainActivity.activeInstance != null &&
                        MainActivity.activeInstance!!.resumed &&
                        MainActivity.activeInstance!!.glassSource != null)
                ) {
                    return@Backdrop MainActivity.activeInstance!!.glassSource!!.get()
                }
                null
            }

        val cells = ArrayList<View?>()
        val card = buildCard(svcCtx, screenW, screenH, u, blurryMode, overlayBackdrop, cells)
        layer.addView(card, card.getLayoutParams())
        I18n.keepLtr(svcCtx, layer)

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
        wlp.gravity = Gravity.CENTER
        if (blurryMode && android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                wlp.setBlurBehindRadius(dp(u, 48f))
            } catch (ignored: Throwable) {}
        }

        OverlayTree.install(layer)
        wm.addView(layer, wlp)
        activeWm = wm
        activeHostView = null
        activeRoot = layer
        activeCells.clear()
        activeCells.addAll(cells)

        layer.setAlpha(0f)
        card.setScaleX(0.95f)
        card.setScaleY(0.95f)
        card.setTranslationY(dp(u, 10f).toFloat())
        if (!cells.isEmpty()) cells.get(0)!!.requestFocus()

        val revealed = booleanArrayOf(false)
        val revealNow = Runnable {
            if (revealed[0] || activeRoot !== layer) return@Runnable
            revealed[0] = true
            animateOpen(layer, card, u, cells, null)
        }

        if (
            (blurryMode &&
                !videoPlaying &&
                liveBlurHolder[0] == null &&
                android.os.Build.VERSION.SDK_INT >= 30 &&
                svcCtx is android.accessibilityservice.AccessibilityService)
        ) {
            MAIN.postDelayed(revealNow, 85)
            ControlPanelOverlay.captureLiveScreenBlurAsync(
                svcCtx as android.accessibilityservice.AccessibilityService,
                screenW,
                screenH,
                { blurred ->
                    if (activeRoot !== layer) {
                        if (blurred != null && !blurred.isRecycled()) blurred.recycle()
                        return@captureLiveScreenBlurAsync
                    }
                    if (
                        blurred != null &&
                            blurBg != null &&
                            !ControlPanelOverlay.isMostlyBlack(blurred)
                    ) {
                        liveBlurHolder[0] = blurred
                        blurBg.setBackgroundColor(Color.TRANSPARENT)
                        blurBg.setImageBitmap(blurred)
                        card.invalidate()
                    } else if (blurBg != null) {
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

    private fun createLayer(hostCtx: Context?, playNavSound: Boolean): FrameLayout {
        val layer =
            object : FrameLayout(hostCtx!!) {
                public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                    if (playNavSound) MainActivity.navSound(hostCtx, ev!!)
                    val k = ev!!.getKeyCode()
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
                        if (down) moveFocusInGrid(k)
                        return true
                    }
                    return super.dispatchKeyEvent(ev)
                }
            }
        layer.setClickable(true)
        layer.setFocusable(true)
        layer.setClipChildren(false)
        layer.setClipToPadding(false)
        layer.setOnClickListener({ v -> dismiss() })
        return layer
    }

    private fun animateOpen(
        layer: FrameLayout,
        card: LinearLayout,
        u: Float,
        cells: List<View?>,
        onDone: Runnable?,
    ) {
        layer.setAlpha(0f)
        layer.animate()!!.alpha(1f).setDuration(180).start()
        card.setScaleX(0.95f)
        card.setScaleY(0.95f)
        card.setTranslationY(dp(u, 10f).toFloat())
        card
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(230)
            .setInterpolator(MainActivity.EASE)
            .withEndAction(onDone)
            .start()
        if (!cells.isEmpty()) {
            cells
                .get(0)!!
                .post({
                    if (activeRoot === layer && !cells.isEmpty()) cells.get(0)!!.requestFocus()
                })
        }
    }

    private fun buildCard(
        hostCtx: Context?,
        screenW: Int,
        screenH: Int,
        u: Float,
        blurryMode: Boolean,
        glassBackdrop: LiquidGlass.Backdrop?,
        outCells: MutableList<View?>?,
    ): LinearLayout {

        val cardW = Math.min(screenW - dp(u, 48f), dp(u, 636f))
        val cardH = Math.min(screenH - dp(u, 48f), dp(u, 404f))
        val cardRad = dp(u, 24f).toFloat()

        val card = LinearLayout(hostCtx)
        card.setOrientation(LinearLayout.VERTICAL)
        card.setClickable(true)
        card.setElevation(dp(u, 28f).toFloat())
        card.setClipChildren(true)
        card.setClipToOutline(true)
        card.setOutlineProvider(
            object : android.view.ViewOutlineProvider() {
                public override fun getOutline(v: View?, outline: android.graphics.Outline?) {
                    outline!!.setRoundRect(0, 0, v!!.getWidth(), v.getHeight(), cardRad)
                }
            }
        )

        val cardBg =
            if (blurryMode)
                LiquidGlass(cardRad, 0x26FFFFFF, glassBackdrop, screenW, screenH, u)
                    .adaptive()
                    .darker(0x52)
            else
                LiquidGlass(cardRad, 0x16FFFFFF, { null }, screenW, screenH, u)
                    .adaptive()
                    .darker(0x3E)
        cardBg.lens = dp(u, 7f).toFloat()
        cardBg.rimStrength = 1.0f
        card.setBackground(cardBg)

        val clp = FrameLayout.LayoutParams(cardW, cardH, Gravity.CENTER)
        card.setLayoutParams(clp)

        // Header matching SceneHome.showOtherAppsSheet
        val header = LinearLayout(hostCtx)
        header.setOrientation(LinearLayout.HORIZONTAL)
        header.setGravity(Gravity.CENTER_VERTICAL)
        header.setPadding(dp(u, 22f), dp(u, 15f), dp(u, 18f), dp(u, 13f))

        val gridGlyph =
            object : View(hostCtx) {
                val gp = Paint(Paint.ANTI_ALIAS_FLAG)
                val rf = RectF()

                protected override fun onDraw(c: Canvas) {
                    gp.setColor(-0x19000001)
                    val sz = dp(u, 7f).toFloat()
                    val g = dp(u, 2.6f).toFloat()
                    val r = dp(u, 2.2f).toFloat()
                    val ox = (getWidth() - (sz * 2 + g)) / 2f
                    val oy = (getHeight() - (sz * 2 + g)) / 2f
                    for (row in 0..1) {
                        for (col in 0..1) {
                            val x = ox + col * (sz + g)
                            val y = oy + row * (sz + g)
                            rf.set(x, y, x + sz, y + sz)
                            c.drawRoundRect(rf, r, r, gp)
                        }
                    }
                }
            }
        val glp = LinearLayout.LayoutParams(dp(u, 20f), dp(u, 20f))
        glp.rightMargin = dp(u, 10f)
        header.addView(gridGlyph, glp)

        val sheetTitle = TextView(hostCtx)
        sheetTitle.setText(I18n.resourceString(hostCtx, R.string.text_applications))
        sheetTitle.setTextColor(-0xd000001)
        sheetTitle.setTypeface(Ui.font(hostCtx, "semibold"))
        Ui.textSize(sheetTitle, 17f)
        sheetTitle.setSingleLine(true)
        header.addView(
            sheetTitle,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        card.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val divider = View(hostCtx)
        divider.setBackgroundColor(0x1FFFFFFF)
        card.addView(
            divider,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, Math.round(0.8f * u)),
            ),
        )

        val apps = MainActivity.loadVisibleAppsForOverlay(hostCtx)
        if (apps.isEmpty()) {
            val empty = TextView(hostCtx)
            empty.setText(I18n.resourceString(hostCtx, R.string.text_applications))
            empty.setTextColor(-0x77000001)
            empty.setGravity(Gravity.CENTER)
            Ui.textSize(empty, 14f)
            card.addView(
                empty,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            return card
        }

        val sv = ScrollView(hostCtx)
        sv.setVerticalScrollBarEnabled(false)
        sv.setClipToPadding(false)
        sv.setClipChildren(false)
        sv.setFocusable(false)
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER)

        val grid = LinearLayout(hostCtx)
        grid.setOrientation(LinearLayout.VERTICAL)
        grid.setClipChildren(false)
        grid.setClipToPadding(false)
        grid.setPadding(dp(u, 20f), dp(u, 16f), dp(u, 20f), dp(u, 18f))

        val cellW = dp(u, 116f)
        val cellH = dp(u, 102f)
        val rows = (apps.size + GRID_COLS - 1) / GRID_COLS
        for (r in 0 until rows) {
            val row = LinearLayout(hostCtx)
            row.setOrientation(LinearLayout.HORIZONTAL)
            row.setClipChildren(false)
            row.setClipToPadding(false)
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            if (r > 0) rlp.topMargin = dp(u, 10f)

            for (c in 0 until GRID_COLS) {
                val idx = r * GRID_COLS + c
                if (idx >= apps.size) {
                    val spacer = View(hostCtx)
                    row.addView(spacer, LinearLayout.LayoutParams(cellW, cellH))
                    continue
                }
                val app = apps.get(idx)
                val cell = OverlayUi.application(hostCtx!!, app!!)
                val rowRef = row
                cell.setOnFocusChangeListener({ v, has ->
                    if (has) {
                        v!!.post({
                            val yTop = rowRef.getTop() - dp(u, 14f)
                            val yBot = rowRef.getBottom() + dp(u, 18f)
                            val curY = sv.getScrollY()
                            val h = sv.getHeight()
                            if (h > 0) {
                                if (yTop < curY) sv.smoothScrollTo(0, Math.max(0, yTop))
                                else if (yBot > curY + h) sv.smoothScrollTo(0, yBot - h)
                            }
                        })
                    }
                })
                cell.setOnClickListener({ v -> launchEntry(hostCtx, app) })
                row.addView(cell, LinearLayout.LayoutParams(cellW, cellH))
                outCells!!.add(cell)
            }
            grid.addView(row, rlp)
        }

        sv.addView(
            grid,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        card.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return card
    }

    private fun launchEntry(c: Context?, app: MainActivity.AppEntry?) {
        dismiss()
        if (app == null || app.launch == null) return
        PinLock.guardAppLaunch(
            c,
            app.pkg,
            app.label,
            {
                if (app.pkg != null && !app.pkg!!.isEmpty()) {
                    RecentAppsOverlay.recordAppUsed(c, app.pkg, true)
                }
                val launch =
                    Intent(app.launch)
                        .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                        )
                try {
                    c!!.startActivity(launch)
                } catch (ignored: Exception) {}
            },
        )
    }

    private fun moveFocusInGrid(keyCode: Int) {
        if (activeCells.isEmpty()) return
        var cur = -1
        for (i in activeCells.indices) {
            if (activeCells.get(i)!!.hasFocus()) {
                cur = i
                break
            }
        }
        if (cur < 0) {
            activeCells.get(0)!!.requestFocus()
            return
        }
        var next = cur
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (cur > 0) next = cur - 1
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (cur + 1 < activeCells.size) next = cur + 1
            KeyEvent.KEYCODE_DPAD_UP -> if (cur - GRID_COLS >= 0) next = cur - GRID_COLS
            KeyEvent.KEYCODE_DPAD_DOWN ->
                if (cur + GRID_COLS < activeCells.size) next = cur + GRID_COLS
                else if (cur / GRID_COLS < (activeCells.size - 1) / GRID_COLS)
                    next = activeCells.size - 1
            else -> {}
        }
        if (next != cur) {
            activeCells.get(next)!!.requestFocus()
        }
    }

    private fun dp(unit: Float, dp: Float): Int {
        return Math.round(dp * unit)
    }
}
