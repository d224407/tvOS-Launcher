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
import com.techgenius.tvoslauncher.MainActivity.Companion.EASE
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.NotificationsPanel
import com.techgenius.tvoslauncher.controlpanel.buildControlPanelView
import com.techgenius.tvoslauncher.controlpanel.cleanMemory
import com.techgenius.tvoslauncher.controlpanel.dismiss
import com.techgenius.tvoslauncher.controlpanel.isBlurryBgMode
import com.techgenius.tvoslauncher.controlpanel.isItemEnabled
import com.techgenius.tvoslauncher.controlpanel.memoryState
import com.techgenius.tvoslauncher.controlpanel.memoryUsed
import com.techgenius.tvoslauncher.controlpanel.openInputs
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.notifyMemoryCleaned
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.showGearSheet
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

// ---------------------------------------------------------------- Control Center

/**
 * tvOS 26 Control Center (per Apple's reference): glass tiles under the status row \u2014 a
 * square Power tile, Wi-Fi and Do Not Disturb capsules, Audio and Sleep Timer capsules, and a
 * row of round shortcuts. Geometry in design units: 141-wide columns, 13 gaps.
 */
internal fun MainActivity.showControlCenter() {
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

// ---------------------------------------------------------------- memory

internal fun MainActivity.memoryUsed(): Float {
    val am = getSystemService(android.app.ActivityManager::class.java)
    val mi = android.app.ActivityManager.MemoryInfo()
    am!!.getMemoryInfo(mi)
    return if (mi.totalMem > 0) 1f - mi.availMem / mi.totalMem.toFloat() else 0f
}

internal fun MainActivity.memoryState(): String? {
    return Math.round(memoryUsed() * 100).toString() +
        I18n.resourceString(this, R.string.text_used_clean)
}

/** A thin usage bar under the Memory tile's text. */
internal fun MainActivity.addMemoryBar(tile: View?) {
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

internal fun MainActivity.updateMemoryBar() {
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

/**
 * Clean: close the apps you've opened since the last clean. With tvOS Launcher's accessibility
 * switch on, it presses Force stop on each app's info page (what you'd do by hand); otherwise
 * Android is asked to drop their background processes. The memory freed is measured.
 */
internal fun MainActivity.cleanMemory() {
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
