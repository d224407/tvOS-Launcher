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
import com.techgenius.tvoslauncher.MainActivity.Companion.EASE
import com.techgenius.tvoslauncher.MainActivity.Companion.hasCustomAppName
import com.techgenius.tvoslauncher.MainActivity.Companion.isDescendantOf
import com.techgenius.tvoslauncher.MainActivity.Companion.releaseOverlayTreeResources
import com.techgenius.tvoslauncher.MainActivity.Companion.setCustomAppName
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.NotificationsPanel
import com.techgenius.tvoslauncher.controlpanel.dismiss
import com.techgenius.tvoslauncher.controlpanel.findBottomRowClosest
import com.techgenius.tvoslauncher.controlpanel.redirectMediaEntry
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.invalidateAppLogoCache
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.showGearSheet
import com.techgenius.tvoslauncher.settings.isDescendantOf
import com.techgenius.tvoslauncher.settings.row
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.GlassMenus
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.clearCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.hasCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.setCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.showAppIconEditor
import com.techgenius.tvoslauncher.wallpaper.showImageFilePicker
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

// ---------------------------------------------------------------- options

internal fun MainActivity.promptRenameApp(a: AppEntry?, onDone: Runnable?) {
    if (a == null) return
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setText(if (a.label != null) a.label else "")
    `in`.setSelection(`in`.getText()!!.length)
    val box = FrameLayout(this)
    val pad = dp(16f)
    box.setPadding(pad, pad / 2, pad, 0)
    box.addView(`in`)

    val fallback =
        if ((a.defaultLabel != null && !a.defaultLabel!!.isEmpty())) a.defaultLabel else a.label
    val b =
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(I18n.resourceString(this, R.string.text_rename_app))!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this, R.string.text_save),
                { d, w ->
                    var n: String? = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (n!!.length > 32) n = n.substring(0, 32)
                    if (n.isEmpty() || (fallback != null && n == fallback)) {
                        setCustomAppName(this, a.key, a.pkg, "")
                        a.label = fallback
                    } else {
                        setCustomAppName(this, a.key, a.pkg, n)
                        a.label = n
                    }
                    if (onDone != null) onDone.run()
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this, R.string.text_cancel),
                { d, w -> if (onDone != null) onDone.run() },
            )!!
            .setOnCancelListener({ d -> if (onDone != null) onDone.run() })

    if (hasCustomAppName(this, a.key, a.pkg)) {
        b!!.setNeutralButton(
            I18n.resourceString(this, R.string.text_reset_a1f27d),
            { d, w ->
                setCustomAppName(this, a.key, a.pkg, "")
                if (fallback != null) a.label = fallback
                if (onDone != null) onDone.run()
            },
        )
    }

    val dlg = b!!.show()
    Ui.setupDialogEditText(`in`, dlg)
    val btnIds =
        intArrayOf(
            android.content.DialogInterface.BUTTON_POSITIVE,
            android.content.DialogInterface.BUTTON_NEUTRAL,
            android.content.DialogInterface.BUTTON_NEGATIVE,
        )
    val hMargin = dp(6f)
    val vMargin = dp(5f)
    for (id in btnIds) {
        val btn = dlg!!.getButton(id)
        if (btn != null) {
            btn.setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            val lp = btn.getLayoutParams()
            if (lp is ViewGroup.MarginLayoutParams) {
                val mlp = lp as ViewGroup.MarginLayoutParams?
                mlp!!.leftMargin = hMargin
                mlp.rightMargin = hMargin
                mlp.topMargin = vMargin
                mlp.bottomMargin = vMargin
                btn.setLayoutParams(mlp)
            }
        }
    }
    `in`.requestFocus()
}

internal fun MainActivity.promptChangeAppIcon(a: AppEntry?, onDone: Runnable?) {
    if (a == null) return
    val hasCustom = CustomMedia.hasCustomAppIcon(this, a.key, a.pkg)
    val resetLabel =
        if (hasCustom) I18n.resourceString(this, R.string.text_reset_to_default_icon) else null
    val onReset =
        if (hasCustom)
            Runnable {
                CustomMedia.clearCustomAppIcon(this, a.key, a.pkg)
                if (sceneHome != null) sceneHome!!.invalidateAppLogoCache(a)
                toast(I18n.resourceString(this, R.string.text_app_icon_reset_to_default))
                if (onDone != null) onDone.run()
            }
        else null

    CustomMedia.showImageFilePicker(
        this,
        I18n.resourceString(this, R.string.text_change_app_icon) + " — " + a.label,
        true,
        512,
        512,
        resetLabel,
        onReset,
        { bmp ->
            CustomMedia.showAppIconEditor(
                this,
                a.label,
                bmp,
                a.color,
                { editedBmp ->
                    if (CustomMedia.setCustomAppIcon(this, a.key, a.pkg, editedBmp)) {
                        if (sceneHome != null) sceneHome!!.invalidateAppLogoCache(a)
                        toast(I18n.resourceString(this, R.string.text_app_icon_updated))
                        if (onDone != null) onDone.run()
                    }
                },
            )
        },
    )
}

internal fun MainActivity.showSettingsSheet() {
    if (sceneHome != null) {
        sceneHome!!.showGearSheet(ccButton)
    } else {
        returningFromSettings = true
        startActivity(Intent(this, SettingsActivity::class.java))
    }
}

/**
 * Full-screen profile switcher (Apple TV "Who's Watching?"): the Home Screen blurred and dimmed
 * behind, a centred title and a centred row of large avatars with a green check on the current
 * one, plus Add User.
 */
internal fun MainActivity.showProfilePicker(onWake: Boolean) {
    dropPicker()
    popoverReturn =
        if (onWake) null
        else
            (if (Scenes.isScenesLook(this) && sceneHome != null) sceneHome!!.whoBar
            else avatarView)
    stopSway(null)
    val layer = FrameLayout(this)
    layer.setClickable(true)
    layer.setFocusable(false)
    layer.setClipChildren(false)
    addBlurredBackdrop(layer, -0x4d000000)

    val col = LinearLayout(this)
    col.setOrientation(LinearLayout.VERTICAL)
    col.setGravity(Gravity.CENTER_HORIZONTAL)
    col.setClipChildren(false)
    col.setClipToPadding(false)
    val title = text(30f, Ui.font(this, "display"), 1f)
    title!!.setText(
        if (onWake) I18n.resourceString(this, R.string.text_who_s_watching)
        else I18n.resourceString(this, R.string.text_switch_profile)
    )
    title.setLetterSpacing(-0.02f)
    val tlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    tlp.bottomMargin = dp(34f)
    col.addView(title, tlp)

    val row = LinearLayout(this)
    row.setOrientation(LinearLayout.HORIZONTAL)
    row.setGravity(Gravity.CENTER)
    row.setClipChildren(false)
    row.setClipToPadding(false)
    profileAvatarSize = dp(120f)
    val ps = Profiles.list(this)
    val cur = Profiles.current(this)!!.id
    val cells = ArrayList<View?>()
    for (p in ps) {
        val locked = PinLock.hasProfilePin(this, p!!.id)
        val label = (if (locked) "\uD83D\uDD12 " else "") + I18n.profileName(this, p.name)
        val cell =
            profileCell(Profiles.avatar(this, p, profileAvatarSize), label, false, p.id == cur)
        cell.setTag(p.id)
        val requirePin = bootLockActive
        cell.setOnClickListener({ v ->
            PinLock.guardProfileSwitch(
                this,
                p,
                requirePin,
                {
                    bootLockActive = false
                    PinLock.markBootUnlocked(this)
                    switchProfile(p.id!!)
                    popoverReturn = null
                    closeProfilePicker()
                },
            )
        })
        // Long-press OK (like the Menu key): Change Emoji, Rename, Change Colour, Delete.
        cell.setOnLongClickListener({ v ->
            if (!bootLockActive) profileMenu(v)
            true
        })
        cells.add(cell)
    }
    if (Profiles.canAdd(this) && !bootLockActive) {
        val add =
            profileCell(null, I18n.resourceString(this, R.string.text_add_user), true, false)
        add.setOnClickListener({ v ->
            askName(
                I18n.resourceString(this, R.string.text_new_profile),
                "",
                { name ->
                    if (Profiles.add(this, name) != null) {
                        refreshAvatar()
                        showProfilePicker(false)
                    }
                },
            )
        })
        cells.add(add)
    }
    // Each cell is as wide as its circle grown on focus plus room for the name, so they never
    // overlap.
    for (c in cells) {
        val clp =
            LinearLayout.LayoutParams(
                profileAvatarSize + dp(44f),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        clp.rightMargin = dp(10f)
        clp.leftMargin = clp.rightMargin
        row.addView(c, clp)
    }
    profileAvatarSize = 0
    col.addView(row)
    pickerCells = cells
    layer.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        ),
    )

    root!!.addView(layer, match())
    pickerLayer = layer
    blockUnderPicker(layer)
    val oldFocus = getCurrentFocus()
    if (oldFocus != null && !isDescendantOf(oldFocus, layer)) oldFocus.clearFocus()
    layer.setAlpha(0f)
    col.setScaleX(0.96f)
    col.setScaleY(0.96f)
    layer
        .animate()!!
        .alpha(1f)
        .setDuration((if (onWake) 380 else 260).toLong())
        .withEndAction({ hideUnderOverlay(layer) })
        .start()
    col.animate()!!
        .scaleX(1f)
        .scaleY(1f)
        .setDuration((if (onWake) 420 else 300).toLong())
        .setInterpolator(EASE)
        .start()
    var focus: View? = if (cells.isEmpty()) null else cells.get(0)
    for (c in cells) if (cur == c!!.getTag()) focus = c
    if (focus != null) {
        focus.requestFocus()
        // Rebuilt from a dialog (Add User / Rename): take focus once the dialog has gone.
        val f = focus
        handler.postDelayed(
            {
                if (pickerLayer === layer && !pickerCells.contains(getCurrentFocus()))
                    f.requestFocus()
            },
            350,
        )
    }
}

internal fun MainActivity.blockUnderPicker(activeLayer: FrameLayout?) {
    unblockUnderPicker()
    if (activeLayer == null || root == null) return
    for (i in 0 until root!!.getChildCount()) {
        val c = root!!.getChildAt(i)
        if (c !== activeLayer && c !== launchOverlay && c is ViewGroup) {
            val vg = c as ViewGroup?
            if (vg!!.getDescendantFocusability() != ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
                vg.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
                blockedUnderPicker.add(vg)
            }
        }
    }
}

internal fun MainActivity.unblockUnderPicker() {
    for (vg in blockedUnderPicker) {
        if (vg != null) vg.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
    }
    blockedUnderPicker.clear()
}

/** Removes whichever overlay is open (stopping search's work if it was search). */
internal fun MainActivity.dropPicker() {
    detachNotificationsPanel()
    controlCenterOpen = false
    restoreUnderOverlay()
    pickerCells.clear()
    if (pickerLayer == null) return
    val old = pickerLayer
    pickerLayer = null
    if (search != null && old === search!!.layer) releaseSearch()
    root!!.removeView(old)
    releaseOverlayTreeResources(old)
}

/** Directional focus inside a popover: nearest cell whose centre lies in that direction. */
internal fun MainActivity.pickerMove(keyCode: Int): Boolean {
    val cur = getCurrentFocus()
    if (!pickerCells.contains(cur)) {
        if (!pickerCells.isEmpty()) pickerCells.get(0)!!.requestFocus()
        return true
    }
    val a = IntArray(2)
    cur!!.getLocationOnScreen(a)
    val ax = a[0] + cur.getWidth() * cur.getScaleX() / 2f
    val ay = a[1] + cur.getHeight() * cur.getScaleY() / 2f
    var best: View? = null
    var bestScore = java.lang.Float.MAX_VALUE
    for (v in pickerCells) {
        if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
        if (
            ((keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) &&
                !NotificationsPanel.isVisibleInScrollViewport(v))
        )
            continue
        val b = IntArray(2)
        v.getLocationOnScreen(b)
        val dx = b[0] + v.getWidth() * v.getScaleX() / 2f - ax
        val dy = b[1] + v.getHeight() * v.getScaleY() / 2f - ay
        val main: Float
        val cross: Float
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                main = -dx
                cross = dy
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                main = dx
                cross = dy
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                main = -dy
                cross = dx
            }
            else -> {
                main = dy
                cross = dx
            }
        }
        if (main <= dp(4f)) continue
        val score = main + Math.abs(cross) * 2.2f
        if (score < bestScore) {
            bestScore = score
            best = v
        }
    }
    if (best == null && controlCenterOpen && keyCode == KeyEvent.KEYCODE_DPAD_UP) {
        best = ControlPanelOverlay.findBottomRowClosest(pickerCells, cur, ax, dp(24f).toFloat())
    }
    if (controlCenterOpen) {
        best = ControlPanelOverlay.redirectMediaEntry(cur, best)
    }
    if (best != null) best.requestFocus()
    return true
}

internal fun MainActivity.closeProfilePicker() {
    detachNotificationsPanel()
    restoreUnderOverlay()
    pickerCells.clear()
    if (pickerLayer == null) return
    val l = pickerLayer
    pickerLayer = null
    l!!
        .animate()!!
        .alpha(0f)
        .setDuration(220)
        .withEndAction({
            root!!.removeView(l)
            releaseOverlayTreeResources(l)
        })
        .start()
    weatherOpen = false
    controlCenterOpen = false
    weatherCard!!.animate()!!.alpha(weatherAlpha()).setDuration(220).start()
    if (popoverReturn != null && popoverReturn!!.isAttachedToWindow())
        popoverReturn!!.requestFocus()
    else goTop()
    popoverReturn = null
}

/** Menu on a profile: Rename, Change Colour, Delete. */
internal fun MainActivity.profileMenu(cell: View?) {
    if (cell == null || !(cell.getTag() is String)) return
    val id = cell.getTag() as String?
    var p: Profiles.Profile? = null
    for (x in Profiles.list(this)) if (x!!.id == id) p = x
    if (p == null) return
    val prof = p
    val l = ArrayList<String?>()
    val act = ArrayList<Runnable?>()
    l.add(I18n.resourceString(this, R.string.text_rename_f9a6a6))
    act.add({
        askName(
            I18n.resourceString(this, R.string.text_rename_profile),
            prof.name,
            { name ->
                prof.name = name
                Profiles.update(this, prof)
                refreshAvatar()
                showProfilePicker(false)
            },
        )
    })
    l.add(I18n.resourceString(this, R.string.text_change_emoji))
    act.add({
        val free = Profiles.freeEmojis(this, prof.id)
        val items = arrayOfNulls<String?>(free.size)
        var cur = -1
        for (i in free.indices) {
            items[i] = free.get(i) + "   " + Profiles.emojiName(this, free.get(i))
            if (free.get(i) == prof.emoji) cur = i
        }
        GlassChoices(this, I18n.resourceString(this, R.string.text_emoji))
            .setSingleChoiceItems(
                items,
                cur,
                { d, w ->
                    prof.emoji = free.get(w)
                    Profiles.update(this, prof)
                    refreshAvatar()
                    d!!.dismiss()
                    showProfilePicker(false)
                },
            )
            .show()
    })
    l.add(I18n.resourceString(this, R.string.text_change_colour))
    act.add({
        GlassChoices(this, I18n.resourceString(this, R.string.text_colour))
            .setSingleChoiceItems(
                Profiles.colorNames(this),
                prof.color,
                { d, w ->
                    prof.color = w
                    Profiles.update(this, prof)
                    refreshAvatar()
                    d!!.dismiss()
                    showProfilePicker(false)
                },
            )
            .show()
    })
    if (!PinLock.hasProfilePin(this, prof.id)) {
        l.add(I18n.resourceString(this, R.string.profile_pin_set))
        act.add({
            PinLock.promptSetPin(
                this,
                I18n.resourceString(
                    this,
                    R.string.profile_pin_set_title,
                    I18n.profileName(this, prof.name),
                ),
                { pin ->
                    PinLock.setProfilePin(this, prof.id, pin)
                    toast(I18n.resourceString(this, R.string.profile_pin_saved))
                    showProfilePicker(false)
                },
            )
        })
    } else {
        l.add(I18n.resourceString(this, R.string.profile_pin_change))
        act.add({
            PinLock.promptVerifyPin(
                this,
                I18n.profileName(this, prof.name),
                I18n.resourceString(this, R.string.pin_enter_current_sub),
                { pin -> PinLock.verifyProfilePin(this, prof.id, pin) },
                {
                    PinLock.promptSetPin(
                        this,
                        I18n.resourceString(this, R.string.profile_pin_change),
                        { newPin ->
                            PinLock.setProfilePin(this, prof.id, newPin)
                            toast(I18n.resourceString(this, R.string.profile_pin_saved))
                            showProfilePicker(false)
                        },
                    )
                },
            )
        })
        l.add(I18n.resourceString(this, R.string.profile_pin_remove))
        act.add({
            PinLock.promptVerifyPin(
                this,
                I18n.profileName(this, prof.name),
                I18n.resourceString(this, R.string.pin_enter_current_sub),
                { pin -> PinLock.verifyProfilePin(this, prof.id, pin) },
                {
                    PinLock.clearProfilePin(this, prof.id)
                    toast(I18n.resourceString(this, R.string.profile_pin_removed))
                    showProfilePicker(false)
                },
            )
        })
    }
    var del = -1
    if (Profiles.list(this).size > 1) {
        del = l.size
        l.add(I18n.resourceString(this, R.string.text_delete))
        act.add({
            val showDeleteConfirm = Runnable {
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(
                        I18n.resourceString(this, R.string.message_delete_profile, prof.name)
                    )!!
                    .setMessage(
                        I18n.resourceString(
                            this,
                            R.string.text_its_layout_and_continue_watching_list_wi,
                        )
                    )!!
                    .setPositiveButton(
                        I18n.resourceString(this, R.string.text_delete),
                        { d, w ->
                            val wasCurrent = Profiles.current(this)!!.id == prof.id
                            Profiles.delete(this, prof.id)
                            if (wasCurrent) switchProfile(Profiles.current(this)!!.id!!)
                            else refreshAvatar()
                            showProfilePicker(false)
                        },
                    )!!
                    .setNegativeButton(I18n.resourceString(this, R.string.text_cancel), null)!!
                    .show()
            }
            if (PinLock.hasProfilePin(this, prof.id)) {
                PinLock.promptVerifyPin(
                    this,
                    I18n.profileName(this, prof.name),
                    I18n.resourceString(this, R.string.pin_enter_current_sub),
                    { pin -> PinLock.verifyProfilePin(this, prof.id, pin) },
                    showDeleteConfirm,
                )
            } else {
                showDeleteConfirm.run()
            }
        })
    }
    showMenu(cell, I18n.profileName(this, prof.name), l, act, del)
}

/**
 * tvOS-style context menu: a dark Liquid Glass panel beside the focused card, title on top,
 * rows below; the focused row becomes a white pill with dark text. Back closes it.
 */
internal fun MainActivity.showMenu(
    anchor: View?,
    title: String?,
    labels: List<String?>?,
    actions: List<Runnable?>?,
    destructive: Int,
) {
    closeMenu()
    menuReturnFocus = anchor
    stopSway(null)
    menuLayer = FrameLayout(this)
    GlassMenus.actions(
        this,
        menuLayer!!,
        anchor,
        title!!,
        labels.orEmpty().map { it.orEmpty() },
        actions.orEmpty().map { requireNotNull(it) },
        destructive,
    )
}

internal fun MainActivity.closeMenu() {
    if (menuLayer == null) return
    val m = menuLayer
    menuLayer = null
    m!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
    m.animate()!!.alpha(0f).setDuration(150).withEndAction({ root!!.removeView(m) }).start()
    if (menuReturnFocus != null && menuReturnFocus!!.isAttachedToWindow())
        menuReturnFocus!!.requestFocus()
    menuReturnFocus = null
}
