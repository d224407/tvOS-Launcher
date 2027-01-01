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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.focusDock
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.rebuildDock
import com.techgenius.tvoslauncher.scene.refreshKeepWatching
import com.techgenius.tvoslauncher.scene.refreshWhoBar
import com.techgenius.tvoslauncher.setup.list
import com.techgenius.tvoslauncher.setup.profile
import com.techgenius.tvoslauncher.setup.title
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

/** Round profile avatar: indigo-to-pink gradient with a person glyph. */
internal fun MainActivity.avatarBitmap(size: Int): Bitmap? {
    val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.setShader(
        LinearGradient(0f, 0f, 0f, size.toFloat(), -0x575750, -0x7c7c77, Shader.TileMode.CLAMP)
    )
    val r = size / 2f
    c.drawCircle(r, r, r, p)
    p.setShader(null)
    p.setColor(-0xd000001)
    c.drawCircle(r, size * 0.40f, size * 0.17f, p)
    c.save()
    val clip = android.graphics.Path()
    clip.addCircle(r, r, r, android.graphics.Path.Direction.CW)
    c.clipPath(clip)
    c.drawOval(size * 0.20f, size * 0.64f, size * 0.80f, size * 1.10f, p)
    c.restore()
    return b
}

internal fun MainActivity.enterLockScreen(fromExternal: Boolean) {
    lockScreenActive = true
    lockScreenFromExternal = fromExternal
    if (sceneHome != null) {
        sceneHome!!.sceneView!!.isLockScreenMode = true
    }
    enterAmbientShowcase()
}

internal fun MainActivity.enforceBootProfilePinIfNeeded() {
    if (!resumed || isFinishing() || isDestroyed()) return
    if (!SetupActivity.done(this)) return
    if (!PinLock.needsBootUnlock(this)) {
        bootLockActive = false
        return
    }
    if (PinLock.isShowing || bootLockActive) return
    val cur = Profiles.current(this)
    if (cur == null || !PinLock.hasProfilePin(this, cur.id)) return
    val multi = Profiles.list(this).size > 1
    val name = I18n.profileName(this, cur.name)
    val title = I18n.resourceString(this, R.string.profile_unlock_title, name)
    val sub = I18n.resourceString(this, R.string.pin_enter_to_switch_profile)
    PinLock.promptVerifyPin(
        this,
        title,
        sub,
        multi,
        { pin -> PinLock.verifyProfilePin(this, cur.id, pin) },
        {
            bootLockActive = false
            PinLock.markBootUnlocked(this)
        },
        if (multi)
            Runnable {
                bootLockActive = true
                showProfilePicker(true)
            }
        else null,
    )
}

/** Avatar (or glass +) with the name below; the current profile gets a green check. */
internal fun MainActivity.profileCell(avatar: Bitmap?, name: String?, isAdd: Boolean, current: Boolean): View {
    return HomeTiles.profile(this, avatar, name!!, isAdd, current)
}

internal fun MainActivity.refreshAvatar() {
    val multi = Profiles.list(this).size > 1
    if (avatarView != null) {
        avatarView!!.setImageBitmap(Profiles.avatar(this, Profiles.current(this)!!, avatarSize))
        avatarView!!.setVisibility(if (multi) View.VISIBLE else View.GONE)
    }
    if (sceneHome != null) sceneHome!!.refreshWhoBar()
}

/** Switch to a profile: its layout, background, top-shelf tab and Continue Watching. */
internal fun MainActivity.switchProfile(id: String) {
    if (id == Profiles.current(this)!!.id && prefs != null) {
        refreshAvatar()
        return
    }
    Profiles.setCurrent(this, id)
    prefs = Profiles.homePrefs(this)
    refreshAvatar()
    folderMode = false
    moveIndex = -1
    val mode = prefs!!.getString("shelf_mode", "suggest")
    shelfMode = mode
    styleTabs()
    heroItems = ArrayList<Suggestions.Item?>()
    heroIndex = 0
    heroVersion = -1
    heroFront!!.setImageDrawable(null)
    heroBack!!.setImageDrawable(null)

    val scenesMode = Scenes.isScenesLook(this) && sceneHome != null
    if (scenesMode) {
        loadApps()
        shelfEntry = null
        if (glassBg == null || glassBg!!.isRecycled()) {
            val curSceneBg = sceneHome!!.sceneView!!.currentBgBitmap
            if (curSceneBg != null && !curSceneBg.isRecycled()) {
                glassBg = Ui.glassBackdrop(curSceneBg, 192, 108)
            }
        }
        sceneHome!!.refreshWhoBar()
        sceneHome!!.refreshKeepWatching()
        sceneHome!!.rebuildDock()
        LiquidGlass.clearBakedCaches()
        invalidateGlass()
        sceneHome!!.focusDock(0)
    } else {
        wallStyle = prefs!!.getString("wallpaper", "aurora")
        setWallpaper(wallStyle)
        setHeroShown(false)
        loadApps()
        buildGrid()
        shelfEntry = null
        focusIndex(0)
        loadHero()
    }
}
