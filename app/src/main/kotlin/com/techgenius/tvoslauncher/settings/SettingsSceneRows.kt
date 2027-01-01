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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SettingsActivity.Companion.SCENE_THUMB_CACHE
import com.techgenius.tvoslauncher.SettingsActivity.Companion.THUMB_EXEC
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.enableFolderShuffleScene
import com.techgenius.tvoslauncher.scene.enableLockScene
import com.techgenius.tvoslauncher.scene.getSceneOrder
import com.techgenius.tvoslauncher.scene.isLockSceneEnabled
import com.techgenius.tvoslauncher.scene.isSceneEnabled
import com.techgenius.tvoslauncher.scene.setSceneOrder
import com.techgenius.tvoslauncher.scene.toggleLockScene
import com.techgenius.tvoslauncher.scene.toggleScene
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.getNextShuffledFolderBitmap
import com.techgenius.tvoslauncher.wallpaper.getPreferredWallpaperBounds
import com.techgenius.tvoslauncher.wallpaper.getWallpaperShuffleFolderSummary
import com.techgenius.tvoslauncher.wallpaper.hasWallpaperShuffleFolder
import com.techgenius.tvoslauncher.wallpaper.setCustomLockWallpaper
import com.techgenius.tvoslauncher.wallpaper.showImageFilePicker
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.folderShuffleSceneRow() {
    val fid = Scenes.FOLDER_SHUFFLE_ID
    val hasFolder = CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_SCENE)
    val baseTitle = I18n.resourceString(this@folderShuffleSceneRow, R.string.text_folder_shuffle)

    val r = PreviewItem(this, baseTitle, null, null)
    r.setTag("scene:" + fid)
    val tw = u(46f)
    val th = u(26f)
    if (hasFolder) {
        bindCustomThumbAsync(
            r,
            "folder_scene",
            tw * 2,
            th * 2,
            {
                CustomMedia.getNextShuffledFolderBitmap(
                    this,
                    CustomMedia.SCOPE_SCENE,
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
                CustomMedia.getWallpaperShuffleFolderSummary(this, CustomMedia.SCOPE_SCENE)
            if (!summary!!.isEmpty()) {
                runOnUiThread({ if (!isFinishing()) r.caption = baseTitle + "  ·  " + summary })
            }
        })
    }

    val updateCheck = Runnable { r.showSelection(Scenes.isSceneEnabled(this, fid), false) }
    updateCheck.run()
    refreshers.add(updateCheck)
    bindPreviewFocus(r, false)

    r.setOnClickListener({ view ->
        if (!CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_SCENE)) {
            pickFolderForSceneShuffle()
            return@setOnClickListener
        }
        val enabled = Scenes.isSceneEnabled(this, fid)
        if (!enabled) {
            val opts =
                arrayOf<String?>(
                    I18n.resourceString(
                        this@folderShuffleSceneRow,
                        R.string.text_turn_on_folder_shuffle,
                    ),
                    I18n.resourceString(
                        this@folderShuffleSceneRow,
                        R.string.text_choose_folder_768e16,
                    ),
                )
            GlassChoices(
                    this,
                    I18n.resourceString(this@folderShuffleSceneRow, R.string.text_folder_shuffle),
                )
                .setItems(
                    opts,
                    { d, which ->
                        if (which == 0) {
                            Scenes.enableFolderShuffleScene(this, true)
                            rebuildMainRows()
                        } else {
                            pickFolderForSceneShuffle()
                        }
                    },
                )
                .show()
        } else {
            val opts =
                arrayOf<String?>(
                    I18n.resourceString(
                        this@folderShuffleSceneRow,
                        R.string.text_choose_folder_768e16,
                    ),
                    I18n.resourceString(
                        this@folderShuffleSceneRow,
                        R.string.text_turn_off_folder_shuffle,
                    ),
                )
            GlassChoices(
                    this,
                    I18n.resourceString(this@folderShuffleSceneRow, R.string.text_folder_shuffle),
                )
                .setItems(
                    opts,
                    { d, which ->
                        if (which == 0) {
                            pickFolderForSceneShuffle()
                        } else {
                            if (!Scenes.toggleScene(this, fid)) {
                                showStatusMsg(
                                    I18n.resourceString(
                                        this@folderShuffleSceneRow,
                                        R.string.text_one_scene_has_to_stay_on,
                                    )
                                )
                            } else {
                                rebuildMainRows()
                            }
                        }
                    },
                )
                .show()
        }
    })

    r.setOnLongClickListener({ view ->
        pickFolderForSceneShuffle()
        true
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}

internal fun SettingsActivity.lockSceneCheckRow(id: String?, titleText: String?, assetPath: String?) {
    val r = PreviewItem(this, titleText!!, null, null)
    val tw = u(46f)
    val th = u(26f)
    if (assetPath != null && !assetPath.isEmpty()) {
        bindAssetThumbAsync(r, assetPath, tw * 2, th * 2)
    } else {
        val tbmp = MainActivity.makeWallpaperBase(id!!)
        if (tbmp != null) r.artwork = tbmp
    }
    val updateCheck = Runnable { r.showSelection(Scenes.isLockSceneEnabled(this, id), false) }
    updateCheck.run()
    refreshers.add(updateCheck)
    bindPreviewFocus(r, false)

    r.setOnClickListener({ view ->
        if (!Scenes.toggleLockScene(this, id)) {
            showStatusMsg(
                I18n.resourceString(
                    this@lockSceneCheckRow,
                    R.string.text_one_wallpaper_has_to_stay_on,
                )
            )
        } else {
            showStatusMsg(null)
        }
        refreshAll()
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}

internal fun SettingsActivity.pickCustomLockWallpaper() {
    val wb = CustomMedia.getPreferredWallpaperBounds(this)
    CustomMedia.showImageFilePicker(
        this,
        I18n.resourceString(this@pickCustomLockWallpaper, R.string.text_choose_lock_screen_image),
        false,
        wb[0],
        wb[1],
        null,
        null,
        { bmp ->
            if (CustomMedia.setCustomLockWallpaper(this, bmp)) {
                SCENE_THUMB_CACHE.remove("custom_lock")
                Scenes.enableLockScene(this, Scenes.LOCK_CUSTOM_ID, true)
                rebuildMainRows()
                showStatusMsg(
                    I18n.resourceString(
                        this@pickCustomLockWallpaper,
                        R.string.text_custom_lock_screen_image_updated,
                    )
                )
            }
        },
    )
}

internal fun SettingsActivity.classicPhotoRow(
    label: String?,
    assetPath: String?,
    checked: Boolean,
    onClick: Runnable?,
) {
    val r = PreviewItem(this, label!!, null, null)
    val tw = u(46f)
    val th = u(26f)
    bindAssetThumbAsync(r, assetPath, tw * 2, th * 2)
    r.showSelection(checked, false)
    bindPreviewFocus(r, false)

    r.setOnClickListener({ view -> onClick!!.run() })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}

internal fun SettingsActivity.moveLiftedScene(delta: Int) {
    if (liftedSceneId == null || Scenes.CUSTOM_ID == liftedSceneId) return
    val order = ArrayList<String?>()
    for (id in Scenes.getSceneOrder(this)) {
        if (Scenes.CUSTOM_ID != id) order.add(id)
    }
    val idx = order.indexOf(liftedSceneId)
    val target = idx + delta
    if (idx < 0 || target < 0 || target >= order.size) return
    val moved = order.removeAt(idx)
    order.add(target, moved)
    order.add(Scenes.CUSTOM_ID)
    Scenes.setSceneOrder(this, order)
    val keepLifted = liftedSceneId
    rebuildMainRows()
    liftedSceneId = keepLifted
    focusSceneById(keepLifted)
}

internal fun SettingsActivity.focusSceneById(sceneId: String?) {
    val tag = "scene:" + sceneId!!
    for (i in 0 until list!!.getChildCount()) {
        val v = list!!.getChildAt(i)
        if (tag == v!!.getTag()) {
            inRows = true
            v.requestFocus()
            updateSidebarStyles()
            return
        }
    }
    focusFirstRow()
}
