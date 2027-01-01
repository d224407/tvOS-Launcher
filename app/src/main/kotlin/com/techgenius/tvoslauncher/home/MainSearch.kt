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
import com.techgenius.tvoslauncher.MainActivity.Companion.BACK_HOLD_MS
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.search.SearchPanel
import com.techgenius.tvoslauncher.search.clear
import com.techgenius.tvoslauncher.search.firstKey
import com.techgenius.tvoslauncher.search.match
import com.techgenius.tvoslauncher.search.q
import com.techgenius.tvoslauncher.search.release
import com.techgenius.tvoslauncher.search.setQuery
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

// ---------------------------------------------------------------- Search

/** Opens search over the blurred Home Screen; q (adb hook, voice) starts with that text. */
internal fun MainActivity.showSearch(q: String?) {
    dropPicker()
    closeMenu()
    stopSway(null)
    if (
        (Scenes.isScenesLook(this) &&
            sceneHome != null &&
            sceneHome!!.searchBtn != null &&
            sceneHome!!.searchBtn!!.getVisibility() == View.VISIBLE)
    ) {
        popoverReturn = sceneHome!!.searchBtn
    } else if (
        !Scenes.isScenesLook(this) &&
            searchButton != null &&
            searchButton!!.getVisibility() == View.VISIBLE
    ) {
        popoverReturn = searchButton
    } else {
        popoverReturn =
            if (Scenes.isScenesLook(this) && sceneHome != null) sceneHome!!.moonBtn
            else ccButton
    }
    search = SearchPanel(this)
    pickerLayer = search!!.layer
    pickerCells = ArrayList<View?>()
    root!!.addView(search!!.layer, match())
    search!!.firstKey()!!.requestFocus() // only possible once the layer is attached
    val opened = search
    search!!.layer!!.setAlpha(0f)
    // Once search covers the screen, the Home layers under it stop drawing (the backdrop is a
    // snapshot).
    search!!
        .layer!!
        .animate()!!
        .alpha(1f)
        .setDuration(200)
        .withEndAction({
            if (search != opened) return@withEndAction
            hiddenUnderSearch.clear()
            for (i in 0 until root!!.getChildCount()) {
                val c = root!!.getChildAt(i)
                if (
                    c !== opened!!.layer &&
                        c !== launchOverlay &&
                        c!!.getVisibility() == View.VISIBLE
                ) {
                    c.setVisibility(View.INVISIBLE)
                    hiddenUnderSearch.add(c)
                }
            }
        })
        .start()
    if (q != null && !q.isEmpty()) search!!.setQuery(q)
}

/**
 * The remote shortcut for Search: hold Back on Home. A short press must still behave exactly as
 * before, so Back is held back until it is released (or held long enough), then replayed.
 */
internal fun MainActivity.holdBackSearch(ev: KeyEvent): Boolean {
    if (ev.getKeyCode() != KeyEvent.KEYCODE_BACK || replayingBack) return false
    if (ev.getAction() == KeyEvent.ACTION_DOWN) {
        if (ev.getRepeatCount() == 0) {
            backDown = KeyEvent(ev)
            handler.removeCallbacks(backHold)
            handler.postDelayed(backHold, BACK_HOLD_MS)
        }
        return true
    }
    handler.removeCallbacks(backHold)
    val d = backDown
    backDown = null
    if (d == null) return true
    replayingBack = true
    try {
        dispatchKeyEvent(d)
        dispatchKeyEvent(ev)
    } finally {
        replayingBack = false
    }
    return true
}

/**
 * Keyboard shortcuts on Home (a USB/Bluetooth keyboard, not the remote): typing a letter or
 * digit opens Search with it typed; "/", Ctrl+F and Ctrl+K open it empty.
 */
internal fun MainActivity.keyboardSearch(ev: KeyEvent): Boolean {
    if (ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() > 0) return false
    val dev = ev.getDevice()
    if (
        dev == null ||
            dev.getKeyboardType() != android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC
    )
        return false
    val k = ev.getKeyCode()
    val shortcut =
        ((ev.isCtrlPressed() && (k == KeyEvent.KEYCODE_F || k == KeyEvent.KEYCODE_K)) ||
            (k == KeyEvent.KEYCODE_SLASH && !ev.isCtrlPressed() && !ev.isAltPressed()))
    val ch =
        if (ev.isCtrlPressed() || ev.isAltPressed() || ev.isMetaPressed()) 0
        else ev.getUnicodeChar()
    if (!shortcut && !Character.isLetterOrDigit(ch)) return false
    swallowUp = true // the key's release must not reach the search screen
    showSearch(if (shortcut) null else (ch.toChar()).toString().lowercase())
    return true
}

internal fun MainActivity.closeSearch() {
    if (search == null) return
    val l = search!!.layer
    releaseSearch()
    if (pickerLayer === l) {
        pickerLayer = null
        l!!
            .animate()!!
            .alpha(0f)
            .setDuration(200)
            .withEndAction({ root!!.removeView(l) })
            .start()
    }
    if (popoverReturn != null && popoverReturn!!.isAttachedToWindow())
        popoverReturn!!.requestFocus()
    else goTop()
    popoverReturn = null
}

internal fun MainActivity.releaseSearch() {
    restoreUnderOverlay()
    if (search == null) return
    search!!.release()
    search = null
}
