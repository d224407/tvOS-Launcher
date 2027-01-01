package com.techgenius.tvoslauncher.settings

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SettingsActivity.Companion.SCENE_THUMB_CACHE
import com.techgenius.tvoslauncher.SettingsActivity.Companion.THUMB_EXEC
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.clockColorLabel
import com.techgenius.tvoslauncher.scene.cycleClockColor
import com.techgenius.tvoslauncher.scene.enableLockScene
import com.techgenius.tvoslauncher.scene.isLockSceneEnabled
import com.techgenius.tvoslauncher.scene.toggleLockScene
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.getCustomLockWallpaper
import com.techgenius.tvoslauncher.wallpaper.getNextShuffledFolderBitmap
import com.techgenius.tvoslauncher.wallpaper.getWallpaperShuffleFolderSummary
import com.techgenius.tvoslauncher.wallpaper.hasCustomLockWallpaper
import com.techgenius.tvoslauncher.wallpaper.hasWallpaperShuffleFolder
import com.techgenius.tvoslauncher.wallpaper.showFolderPicker
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.pageProfiles() {
    section(I18n.resourceString(this@pageProfiles, R.string.text_people_c31d4d))
    val ps = Profiles.list(this)
    val curId = Profiles.current(this)!!.id
    for (i in ps.indices) {
        val p = ps.get(i)
        val isActive = p!!.id == curId
        val hasPin = PinLock.hasProfilePin(this, p.id)
        choiceRow(
            (if (hasPin) "\uD83D\uDD12 " else "") + I18n.profileName(this, p.name),
            if (isActive)
                I18n.resourceString(
                    this@pageProfiles,
                    R.string.text_watching_now_ok_to_switch_or_rename,
                )
            else I18n.resourceString(this@pageProfiles, R.string.text_ok_to_switch_or_edit),
            isActive,
            { openSubMenu("profile_actions:" + p.id!!) },
        )
    }
    if (Profiles.canAdd(this)) {
        row(
            I18n.resourceString(this@pageProfiles, R.string.text_add_a_person_ef7edb),
            { chev() },
            Runnable({ this.promptAddPerson() }),
        )
    }
    section(I18n.resourceString(this@pageProfiles, R.string.text_options))
    row(
        I18n.resourceString(this@pageProfiles, R.string.text_ask_who_is_watching_on_wake),
        {
            if (Profiles.askOnWake(this))
                I18n.resourceString(this@pageProfiles, R.string.status_on)
            else I18n.resourceString(this@pageProfiles, R.string.status_off)
        },
        { Profiles.setAskOnWake(this, !Profiles.askOnWake(this)) },
    )
    infoNote(
        I18n.resourceString(
            this@pageProfiles,
            R.string.text_each_person_keeps_their_own_keep_watchin,
        )
    )
}

internal fun SettingsActivity.clockColorRow() {
    row(
        I18n.resourceString(this@clockColorRow, R.string.text_clock_color),
        { Scenes.clockColorLabel(this) },
        {
            Scenes.cycleClockColor(this)
            refreshAll()
        },
    )
}

internal fun SettingsActivity.lockCustomImageRow() {
    val cid = Scenes.LOCK_CUSTOM_ID
    val hasCustom = CustomMedia.hasCustomLockWallpaper(this)
    val r =
        PreviewItem(
            this,
            I18n.resourceString(this@lockCustomImageRow, R.string.text_custom_image),
            null,
            null,
        )
    val tw = u(46f)
    val th = u(26f)
    if (hasCustom) {
        bindCustomThumbAsync(
            r,
            "custom_lock",
            tw * 2,
            th * 2,
            { CustomMedia.getCustomLockWallpaper(this, tw * 2, th * 2) },
        )
    } else {
        r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
    }
    val updateCheck = Runnable { r.showSelection(Scenes.isLockSceneEnabled(this, cid), false) }
    updateCheck.run()
    refreshers.add(updateCheck)
    bindPreviewFocus(r, false)

    r.setOnClickListener({ view ->
        if (!CustomMedia.hasCustomLockWallpaper(this)) {
            pickCustomLockWallpaper()
            return@setOnClickListener
        }
        val enabled = Scenes.isLockSceneEnabled(this, cid)
        val opts =
            if (enabled)
                arrayOf<String?>(
                    I18n.resourceString(
                        this@lockCustomImageRow,
                        R.string.text_choose_image_44c803,
                    ),
                    I18n.resourceString(
                        this@lockCustomImageRow,
                        R.string.text_turn_off_custom_image,
                    ),
                )
            else
                arrayOf<String?>(
                    I18n.resourceString(
                        this@lockCustomImageRow,
                        R.string.text_turn_on_custom_image,
                    ),
                    I18n.resourceString(
                        this@lockCustomImageRow,
                        R.string.text_choose_image_44c803,
                    ),
                )
        GlassChoices(
                this,
                I18n.resourceString(this@lockCustomImageRow, R.string.text_custom_image),
            )
            .setItems(
                opts,
                { d, which ->
                    if (enabled) {
                        if (which == 0) pickCustomLockWallpaper()
                        else {
                            Scenes.toggleLockScene(this, cid)
                            rebuildMainRows()
                        }
                    } else {
                        if (which == 0) {
                            Scenes.enableLockScene(this, cid, true)
                            rebuildMainRows()
                        } else {
                            pickCustomLockWallpaper()
                        }
                    }
                },
            )
            .show()
    })
    r.setOnLongClickListener({ view ->
        pickCustomLockWallpaper()
        true
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}

internal fun SettingsActivity.pickLockFolderShuffle() {
    CustomMedia.showFolderPicker(
        this,
        CustomMedia.SCOPE_LOCK,
        I18n.resourceString(
            this@pickLockFolderShuffle,
            R.string.text_choose_lock_screen_folder_to_shuffle,
        ),
        { dir ->
            SCENE_THUMB_CACHE.remove("folder_lock")
            Scenes.enableLockScene(this, Scenes.LOCK_FOLDER_SHUFFLE_ID, true)
            rebuildMainRows()
            val name = dir!!.getName()
            showStatusMsg(
                I18n.resourceString(
                    this,
                    if (name.isEmpty()) R.string.lock_folder_shuffle_enabled_empty
                    else R.string.lock_folder_shuffle_enabled,
                    name,
                )
            )
        },
    )
}

internal fun SettingsActivity.lockFolderShuffleRow() {
    val fid = Scenes.LOCK_FOLDER_SHUFFLE_ID
    val hasFolder = CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_LOCK)
    val baseTitle = I18n.resourceString(this@lockFolderShuffleRow, R.string.text_folder_shuffle)

    val r = PreviewItem(this, baseTitle, null, null)
    val tw = u(46f)
    val th = u(26f)
    if (hasFolder) {
        bindCustomThumbAsync(
            r,
            "folder_lock",
            tw * 2,
            th * 2,
            {
                CustomMedia.getNextShuffledFolderBitmap(
                    this,
                    CustomMedia.SCOPE_LOCK,
                    tw * 2,
                    th * 2,
                    false,
                )
            },
        )
    } else {
        r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
    }
    if (hasFolder) {
        THUMB_EXEC.execute({
            val summary =
                CustomMedia.getWallpaperShuffleFolderSummary(this, CustomMedia.SCOPE_LOCK)
            if (!summary!!.isEmpty()) {
                runOnUiThread({ if (!isFinishing()) r.caption = baseTitle + "  ·  " + summary })
            }
        })
    }

    val updateCheck = Runnable { r.showSelection(Scenes.isLockSceneEnabled(this, fid), false) }
    updateCheck.run()
    refreshers.add(updateCheck)
    bindPreviewFocus(r, false)

    r.setOnClickListener({ view ->
        if (!CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_LOCK)) {
            pickLockFolderShuffle()
            return@setOnClickListener
        }
        val enabled = Scenes.isLockSceneEnabled(this, fid)
        val opts =
            if (enabled)
                arrayOf<String?>(
                    I18n.resourceString(
                        this@lockFolderShuffleRow,
                        R.string.text_choose_folder_768e16,
                    ),
                    I18n.resourceString(
                        this@lockFolderShuffleRow,
                        R.string.text_turn_off_folder_shuffle,
                    ),
                )
            else
                arrayOf<String?>(
                    I18n.resourceString(
                        this@lockFolderShuffleRow,
                        R.string.text_turn_on_folder_shuffle,
                    ),
                    I18n.resourceString(
                        this@lockFolderShuffleRow,
                        R.string.text_choose_folder_768e16,
                    ),
                )
        GlassChoices(
                this,
                I18n.resourceString(this@lockFolderShuffleRow, R.string.text_folder_shuffle),
            )
            .setItems(
                opts,
                { d, which ->
                    if (enabled) {
                        if (which == 0) pickLockFolderShuffle()
                        else {
                            Scenes.toggleLockScene(this, fid)
                            rebuildMainRows()
                        }
                    } else {
                        if (which == 0) {
                            Scenes.enableLockScene(this, fid, true)
                            rebuildMainRows()
                        } else {
                            pickLockFolderShuffle()
                        }
                    }
                },
            )
            .show()
    })
    r.setOnLongClickListener({ view ->
        pickLockFolderShuffle()
        true
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}
