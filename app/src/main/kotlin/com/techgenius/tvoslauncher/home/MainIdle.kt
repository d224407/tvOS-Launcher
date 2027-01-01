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
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.dismiss
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.closeSheet
import com.techgenius.tvoslauncher.scene.focusDock
import com.techgenius.tvoslauncher.scene.getLockIdleMinutes
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.search.closeSheet
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

/**
 * Built-in Ambient Mode fallback when the TV has no external Ambient Mode app installed: hides
 * the dock and Control Panel icon so the background scene, giant glass clock, date, weather,
 * and greeting are showcased full-screen. Any key press restores the UI.
 */
internal fun MainActivity.enterAmbientShowcase() {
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

internal fun MainActivity.exitAmbientShowcase() {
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
internal fun MainActivity.idleSeconds(): Int {
    var sec = Profiles.homePrefs(this)!!.getInt("idle_sec", 20)
    // tvOS Launcher carousel chosen as the screensaver: it always takes over when idle.
    if (
        sec == 0 && !getSharedPreferences("screensaver", android.content.Context.MODE_PRIVATE).getBoolean("allow", true)
    )
        sec = 20
    return sec
}

internal fun MainActivity.resetIdle() {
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
internal fun MainActivity.enterIdle() {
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

internal fun MainActivity.exitIdle() {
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
