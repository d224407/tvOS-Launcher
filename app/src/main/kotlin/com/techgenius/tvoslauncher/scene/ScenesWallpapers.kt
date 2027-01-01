package com.techgenius.tvoslauncher.scene

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.view.View
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.getActiveCustomSlot
import com.techgenius.tvoslauncher.wallpaper.getCustomSlotCount
import com.techgenius.tvoslauncher.wallpaper.getCustomWallpaperSubMode
import com.techgenius.tvoslauncher.wallpaper.hasCustomLockWallpaper
import com.techgenius.tvoslauncher.wallpaper.hasWallpaperShuffleFolder
import com.techgenius.tvoslauncher.wallpaper.isCustomWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.prefs
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.HashMap
import java.util.Locale

internal fun Scenes.isCustomWallpaperSelected(c: Context?): Boolean {
    if (c == null) return false
    for (id in getEnabledSceneIdsRaw(c)) {
        if (customSlotFromId(id) > 0) return true
    }
    return false
}

internal fun Scenes.isRedditWallpaperSelected(c: Context?): Boolean {
    if (c == null) return false
    return getEnabledSceneIdsRaw(c).contains(REDDIT_WALLPAPER_ID)
}

internal fun Scenes.baseSceneId(id: String?): String {
    if (id == null) return ""
    val hash = id.indexOf('#')
    return if (hash >= 0) id.substring(0, hash) else id
}

internal fun Scenes.isScenesLook(c: Context?): Boolean {
    return LOOK_SCENES == getLook(c)
}

internal fun Scenes.getSceneOrder(c: Context?): List<String?> {
    val raw =
        prefs(c!!)!!.getString(
            "scene_order",
            "night,golden,water,fog,dawn,custom,custom_2,custom_3,custom_4,custom_5,folder_shuffle,reddit_wall",
        )
    val out = ArrayList<String?>()
    for (part in raw!!.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
        val p = part.trim({ it <= ' ' })
        if (!p.isEmpty() && byId(p)!!.id == p && !out.contains(p)) {
            out.add(p)
        }
    }
    for (s in ALL) {
        if (!out.contains(s!!.id)) out.add(s.id)
    }
    val slotCount =
        Math.max(MAX_CUSTOM_SCENES, CustomMedia.getCustomSlotCount(c, CustomMedia.SCOPE_SCENE))
    for (i in 1..slotCount) {
        val cid = customId(i)
        if (!out.contains(cid)) out.add(cid)
    }
    if (!out.contains(FOLDER_SHUFFLE_ID)) {
        out.add(FOLDER_SHUFFLE_ID)
    }
    if (!out.contains(REDDIT_WALLPAPER_ID)) {
        out.add(REDDIT_WALLPAPER_ID)
    }
    return out
}

internal fun Scenes.setSceneOrder(c: Context?, order: List<String?>) {
    val sb = StringBuilder()
    for (i in order.indices) {
        if (i > 0) sb.append(',')
        sb.append(order.get(i))
    }
    prefs(c!!)!!.edit()!!.putString("scene_order", sb.toString())!!.apply()
}

internal fun Scenes.getEnabledSceneIdsRaw(c: Context?): List<String?> {
    val raw = prefs(c!!)!!.getString("scene_enabled", "night,golden,water,fog,dawn")
    val enabled = ArrayList<String?>()
    for (part in raw!!.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
        val p = part.trim({ it <= ' ' })
        if (!p.isEmpty() && !enabled.contains(p)) enabled.add(p)
    }
    return enabled
}

internal fun Scenes.getEnabledSceneIds(c: Context?): List<String?> {
    val customModeOn = CustomMedia.isCustomWallpaperEnabled(c, CustomMedia.SCOPE_SCENE)
    val customSubMode = CustomMedia.getCustomWallpaperSubMode(c, CustomMedia.SCOPE_SCENE)
    if (customModeOn) {
        if (customSubMode == CustomMedia.CUSTOM_MODE_REDDIT) {
            return listOf<String?>(REDDIT_WALLPAPER_ID)
        }
        if (
            (customSubMode == CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE &&
                CustomMedia.hasWallpaperShuffleFolder(c, CustomMedia.SCOPE_SCENE))
        ) {
            return listOf<String?>(FOLDER_SHUFFLE_ID)
        }
    }

    val raw = prefs(c!!)!!.getString("scene_enabled", "night,golden,water,fog,dawn")
    val enabled = ArrayList<String?>()
    for (part in raw!!.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
        val p = part.trim({ it <= ' ' })
        val cSlot = customSlotFromId(p)
        if (cSlot > 0) {
            if (
                (!customModeOn ||
                    customSubMode != CustomMedia.CUSTOM_MODE_SINGLE_MULTI ||
                    !CustomMedia.hasCustomSceneWallpaper(c, cSlot))
            ) {
                continue
            }
        }
        if (FOLDER_SHUFFLE_ID == p) {
            if (
                !customModeOn ||
                    !CustomMedia.hasWallpaperShuffleFolder(c, CustomMedia.SCOPE_SCENE)
            ) {
                continue
            }
        }
        if (REDDIT_WALLPAPER_ID == p) {
            if (!customModeOn || customSubMode != CustomMedia.CUSTOM_MODE_REDDIT) {
                continue
            }
        }
        if (!p.isEmpty() && byId(p)!!.id == p && !enabled.contains(p)) {
            enabled.add(p)
        }
    }
    if (customModeOn && customSubMode == CustomMedia.CUSTOM_MODE_SINGLE_MULTI) {
        val customOnly = ArrayList<String?>()
        for (id in enabled) {
            if (customSlotFromId(id) > 0) customOnly.add(id)
        }
        if (customOnly.isEmpty()) {
            val act = CustomMedia.getActiveCustomSlot(c, CustomMedia.SCOPE_SCENE)
            if (CustomMedia.hasCustomSceneWallpaper(c, act)) {
                customOnly.add(customId(act))
            }
        }
        if (!customOnly.isEmpty()) {
            return customOnly
        }
    }
    if (enabled.isEmpty()) enabled.add("night")
    // Order according to scene_order
    val ordered = ArrayList<String?>()
    for (id in getSceneOrder(c)) {
        if (enabled.contains(id)) ordered.add(id)
    }
    if (ordered.isEmpty()) ordered.add("night")
    return ordered
}

internal fun Scenes.isSceneEnabled(c: Context?, id: String?): Boolean {
    val cSlot = customSlotFromId(id)
    if (cSlot > 0 && !CustomMedia.hasCustomSceneWallpaper(c, cSlot)) return false
    if (
        FOLDER_SHUFFLE_ID == id &&
            !CustomMedia.hasWallpaperShuffleFolder(c, CustomMedia.SCOPE_SCENE)
    )
        return false
    return getEnabledSceneIds(c).contains(id) || getEnabledSceneIdsRaw(c).contains(id)
}

internal fun Scenes.isAnyCustomSceneEnabled(c: Context?): Boolean {
    if (CustomMedia.isCustomWallpaperEnabled(c, CustomMedia.SCOPE_SCENE)) return true
    val enabled = getEnabledSceneIds(c)
    for (id in enabled) {
        if (customSlotFromId(id) > 0 || FOLDER_SHUFFLE_ID == id || REDDIT_WALLPAPER_ID == id) {
            return true
        }
    }
    return false
}

internal fun Scenes.enableFolderShuffleScene(c: Context?, enable: Boolean) {
    val enabled = ArrayList<String?>(getEnabledSceneIdsRaw(c))
    if (enable) {
        if (!enabled.contains(FOLDER_SHUFFLE_ID)) enabled.add(FOLDER_SHUFFLE_ID)
        prefs(c!!)!!.edit()!!.putString("prefer_scene_id", FOLDER_SHUFFLE_ID)!!.apply()
    } else {
        if (enabled.size <= 1 && enabled.contains(FOLDER_SHUFFLE_ID)) return
        enabled.remove(FOLDER_SHUFFLE_ID)
    }
    val sb = StringBuilder()
    for (i in enabled.indices) {
        if (i > 0) sb.append(',')
        sb.append(enabled.get(i))
    }
    prefs(c!!)!!.edit()!!.putString("scene_enabled", sb.toString())!!.apply()
}

internal fun Scenes.enableCustomScene(c: Context?, enable: Boolean) {
    enableCustomScene(c, 1, enable)
}

internal fun Scenes.enableCustomScene(c: Context?, slot: Int, enable: Boolean) {
    val cid = customId(slot)
    val enabled = ArrayList<String?>(getEnabledSceneIdsRaw(c))
    if (enable) {
        if (!enabled.contains(cid)) enabled.add(cid)
        prefs(c!!)!!.edit()!!.putString("prefer_scene_id", cid)!!.apply()
    } else {
        if (enabled.size <= 1 && enabled.contains(cid)) return
        enabled.remove(cid)
    }
    val sb = StringBuilder()
    for (i in enabled.indices) {
        if (i > 0) sb.append(',')
        sb.append(enabled.get(i))
    }
    prefs(c!!)!!.edit()!!.putString("scene_enabled", sb.toString())!!.apply()
}

/** Returns false if trying to disable the last remaining active scene. */
internal fun Scenes.toggleScene(c: Context?, id: String?): Boolean {
    val enabled = ArrayList<String?>(getEnabledSceneIds(c))
    if (enabled.contains(id)) {
        if (enabled.size <= 1) return false
        enabled.remove(id)
    } else {
        enabled.add(id)
    }
    val sb = StringBuilder()
    for (i in enabled.indices) {
        if (i > 0) sb.append(',')
        sb.append(enabled.get(i))
    }
    prefs(c!!)!!.edit()!!.putString("scene_enabled", sb.toString())!!.apply()
    return true
}

internal fun Scenes.getEnabledLockSceneIds(c: Context?): List<String?> {
    val defaultLock =
        "night,golden,water,fog,dawn,photo:tessellated-pavement.jpg,photo:grose-valley.jpg,photo:albury-storm.jpg,photo:aresquiers-beach.jpg,photo:vang-vieng-sunset.jpg"
    val raw = prefs(c!!)!!.getString("lock_scene_enabled", defaultLock)
    val enabled = ArrayList<String?>()
    for (part in raw!!.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
        val p = part.trim({ it <= ' ' })
        if (p.isEmpty()) continue
        val cSlot = customSlotFromId(p)
        if (cSlot > 0 && !CustomMedia.hasCustomSceneWallpaper(c, cSlot)) continue
        if (LOCK_CUSTOM_ID == p && !CustomMedia.hasCustomLockWallpaper(c)) continue
        if (
            (LOCK_FOLDER_SHUFFLE_ID == p &&
                !CustomMedia.hasWallpaperShuffleFolder(c, CustomMedia.SCOPE_LOCK))
        )
            continue
        if (!enabled.contains(p)) {
            enabled.add(p)
        }
    }
    if (enabled.isEmpty()) enabled.add("night")
    return enabled
}

internal fun Scenes.isLockSceneEnabled(c: Context?, id: String?): Boolean {
    val cSlot = customSlotFromId(id)
    if (cSlot > 0 && !CustomMedia.hasCustomSceneWallpaper(c, cSlot)) return false
    if (LOCK_CUSTOM_ID == id && !CustomMedia.hasCustomLockWallpaper(c)) return false
    if (
        (LOCK_FOLDER_SHUFFLE_ID == id &&
            !CustomMedia.hasWallpaperShuffleFolder(c, CustomMedia.SCOPE_LOCK))
    )
        return false
    return getEnabledLockSceneIds(c).contains(id)
}

internal fun Scenes.toggleLockScene(c: Context?, id: String?): Boolean {
    val enabled = ArrayList<String?>(getEnabledLockSceneIds(c))
    if (enabled.contains(id)) {
        if (enabled.size <= 1) return false
        enabled.remove(id)
    } else {
        enabled.add(id)
    }
    saveLockScenes(c, enabled)
    return true
}

internal fun Scenes.enableLockScene(c: Context?, id: String?, enable: Boolean) {
    val enabled = ArrayList<String?>(getEnabledLockSceneIds(c))
    if (enable) {
        if (!enabled.contains(id)) enabled.add(id)
        prefs(c!!)!!.edit()!!.putString("prefer_lock_scene_id", id)!!.apply()
    } else {
        if (enabled.size <= 1 && enabled.contains(id)) return
        enabled.remove(id)
    }
    saveLockScenes(c, enabled)
}

internal fun Scenes.saveLockScenes(c: Context?, enabled: List<String?>) {
    val sb = StringBuilder()
    for (i in enabled.indices) {
        if (i > 0) sb.append(',')
        sb.append(enabled.get(i))
    }
    prefs(c!!)!!.edit()!!.putString("lock_scene_enabled", sb.toString())!!.apply()
}
