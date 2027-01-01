package com.techgenius.tvoslauncher.controlpanel

import android.app.ActivityManager
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.home.showSettingsSheet
import com.techgenius.tvoslauncher.settings.u
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.OverlayTree
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.isRedditWallpaperActiveOnCurrentLook
import com.techgenius.tvoslauncher.wallpaper.skipToNextRedditWallpaperOnCurrentLook
import java.util.ArrayList

class ControlPanelItem(val key: String?, val titleResource: Int)

// ---------------------------------------------------------------- Settings Gear Popup Overlay
// (Feature 8 & 10)

fun showSettingsGearPopupOverlay(c: Context?) {
    if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
        MainActivity.activeInstance!!.runOnUiThread({
            MainActivity.activeInstance!!.showSettingsSheet()
        })
        return
    }
    val svc = PowerService.instance
    if (svc == null) {
        ControlPanelOverlay.startExternal(c!!, Intent(c, SettingsActivity::class.java))
        return
    }
    val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
    if (wm == null) {
        ControlPanelOverlay.startExternal(c!!, Intent(c, SettingsActivity::class.java))
        return
    }
    val u = Ui.unit(svc)
    val rootRef = arrayOfNulls<FrameLayout?>(1)
    val rows = ArrayList<View?>()
    val closeSheet = Runnable {
        if (rootRef[0] != null) {
            try {
                wm.removeViewImmediate(rootRef[0])
            } catch (ignored: Exception) {}

            rootRef[0] = null
        }
    }

    val backdrop =
        object : FrameLayout(svc) {
            public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                MainActivity.navSound(svc, ev!!)
                if (
                    ev.getKeyCode() == KeyEvent.KEYCODE_BACK ||
                        ev.getKeyCode() == KeyEvent.KEYCODE_ESCAPE
                ) {
                    if (ev.getAction() == KeyEvent.ACTION_UP) closeSheet.run()
                    return true
                }
                return super.dispatchKeyEvent(ev)
            }
        }
    backdrop.setBackgroundColor(if (ControlPanelOverlay.isBlurryBgMode(svc)) 0x66000000 else 0x33000000)
    backdrop.setClickable(true)
    backdrop.setOnClickListener({ v -> closeSheet.run() })
    rootRef[0] = backdrop

    val card = LinearLayout(svc)
    card.setOrientation(LinearLayout.VERTICAL)
    card.setClipChildren(true)
    card.setClipToPadding(true)
    val pad = ControlPanelOverlay.dp(u, 8f)
    card.setPadding(pad, pad, pad, pad)
    val sbg =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (ControlPanelOverlay.isBlurryBgMode(svc)) intArrayOf(-0x12dbdfd8, -0x19e5e8e2)
            else intArrayOf(-0x37e3e7e2, -0x47e9ebe6),
        )
    sbg.setCornerRadius(ControlPanelOverlay.dp(u, 18f).toFloat())
    sbg.setStroke(Math.max(1, ControlPanelOverlay.dp(u, 1f)), 0x38FFFFFF)
    card.setBackground(sbg)

    val btnHomeSettings =
        ControlPanelOverlay.makeOverlayGearOptionRow(
            svc,
            u,
            "sliders",
            I18n.resourceString(svc, R.string.text_home_settings_2f49b8),
            I18n.resourceString(svc, R.string.text_language_weather_scenes_apps_and_people),
            {
                closeSheet.run()
                ControlPanelOverlay.startExternal(svc, Intent(svc, SettingsActivity::class.java))
            },
        )
    card.addView(btnHomeSettings)
    rows.add(btnHomeSettings)

    val btnTvSettings =
        ControlPanelOverlay.makeOverlayGearOptionRow(
            svc,
            u,
            "gear",
            I18n.resourceString(svc, R.string.text_tv_settings_95b137),
            I18n.resourceString(svc, R.string.text_wi_fi_picture_sound_and_the_rest_of_the),
            {
                closeSheet.run()
                ControlPanelOverlay.startExternal(svc, Intent(Settings.ACTION_SETTINGS))
            },
        )
    val tvlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    tvlp.topMargin = ControlPanelOverlay.dp(u, 2f)
    card.addView(btnTvSettings, tvlp)
    rows.add(btnTvSettings)

    if (CustomMedia.isRedditWallpaperActiveOnCurrentLook(svc)) {
        val btnNextWall =
            ControlPanelOverlay.makeOverlayGearOptionRow(
                svc,
                u,
                "refresh",
                I18n.resourceString(svc, R.string.text_next_wallpaper_b7a1c2),
                I18n.resourceString(svc, R.string.text_skip_to_the_next_reddit_wallpaper),
                {
                    closeSheet.run()
                    Toast.makeText(
                            svc,
                            I18n.resourceString(
                                svc,
                                R.string.text_loading_next_reddit_wallpaper,
                            ),
                            Toast.LENGTH_SHORT,
                        )!!
                        .show()
                    CustomMedia.skipToNextRedditWallpaperOnCurrentLook(svc, null)
                },
            )
        val nwlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        nwlp.topMargin = ControlPanelOverlay.dp(u, 2f)
        card.addView(btnNextWall, nwlp)
        rows.add(btnNextWall)
    }

    for (i in rows.indices) {
        val idx = i
        val r = rows.get(i)
        r!!.setOnKeyListener({ v, kc, ev ->
            if (ev!!.getAction() != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                rows.get((idx - 1 + rows.size) % rows.size)!!.requestFocus()
                return@setOnKeyListener true
            }
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                rows.get((idx + 1) % rows.size)!!.requestFocus()
                return@setOnKeyListener true
            }
            false
        })
    }

    val slp =
        FrameLayout.LayoutParams(
            ControlPanelOverlay.dp(u, 330f),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        )
    backdrop.addView(card, slp)

    var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
    if (ControlPanelOverlay.isBlurryBgMode(svc) && android.os.Build.VERSION.SDK_INT >= 31) {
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
    if (ControlPanelOverlay.isBlurryBgMode(svc) && android.os.Build.VERSION.SDK_INT >= 31) {
        try {
            wlp.setBlurBehindRadius(ControlPanelOverlay.dp(u, 32f))
        } catch (ignored: Throwable) {}
    }
    OverlayTree.install(backdrop)
    wm.addView(backdrop, wlp)
    backdrop.setAlpha(0f)
    card.setScaleX(0.94f)
    card.setScaleY(0.94f)
    backdrop.animate()!!.alpha(1f).setDuration(180).start()
    card
        .animate()!!
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(220)
        .setInterpolator(MainActivity.LIFT)
        .start()
    btnHomeSettings.requestFocus()
}
