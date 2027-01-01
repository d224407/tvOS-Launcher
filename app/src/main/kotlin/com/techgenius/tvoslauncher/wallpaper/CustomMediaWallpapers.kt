package com.techgenius.tvoslauncher.wallpaper

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.customSlotToId
import com.techgenius.tvoslauncher.scene.isCustomWallpaperSelected
import com.techgenius.tvoslauncher.scene.isFolderShuffleSelected
import com.techgenius.tvoslauncher.scene.isRedditWallpaperSelected
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.setSelected
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashMap
import java.util.Locale

// ---------------------------------------------------------------- Custom Wallpapers (Unlimited
// Slots + 3 Modes)

internal fun CustomMedia.isMaxResolutionWallpaperEnabled(c: Context?): Boolean {
    return c != null && prefs(c)!!.getBoolean(KEY_MAX_RES_WALLPAPER, false)
}

internal fun CustomMedia.setMaxResolutionWallpaperEnabled(c: Context?, enabled: Boolean) {
    if (c == null) return
    prefs(c)!!.edit()!!.putBoolean(KEY_MAX_RES_WALLPAPER, enabled)!!.apply()
    clearAllWallpaperCaches()
}

internal fun CustomMedia.getWallpaperQualityLabel(c: Context?): String? {
    return I18n.resourceString(
        c,
        if (isMaxResolutionWallpaperEnabled(c)) R.string.text_wallpaper_quality_max
        else R.string.text_wallpaper_quality_compressed,
    )
}

internal fun CustomMedia.getPreferredWallpaperBounds(c: Context?): IntArray {
    if (!isMaxResolutionWallpaperEnabled(c) || c == null) {
        return intArrayOf(1920, 1080)
    }
    val p = Ui.screen(c)
    val w = Math.min(4096, Math.max(3840, p.x))
    val h = Math.min(4096, Math.max(2160, p.y))
    return intArrayOf(w, h)
}

internal fun CustomMedia.clearAllWallpaperCaches() {
    synchronized(cachedSceneWalls) {
        cachedSceneWalls.clear()
        cachedSceneWallTs.clear()
    }
    synchronized(cachedSceneFgs) {
        cachedSceneFgs.clear()
        cachedSceneFgTs.clear()
    }
    synchronized(cachedClassicWalls) {
        cachedClassicWalls.clear()
        cachedClassicWallTsMap.clear()
    }
    cachedClassicWall = null
    cachedClassicWallTs = -1L
    cachedLockWall = null
    cachedLockWallTs = -1L
    synchronized(folderDeckMap) { folderCurrentBmpMap.clear() }
    synchronized(redditBmpMap) {
        redditBmpMap.clear()
        redditLastFetchMap.clear()
    }
}

internal fun CustomMedia.isCustomWallpaperEnabled(c: Context?, scope: String?): Boolean {
    if (c == null || scope == null) return false
    val sp = prefs(c)
    val key = "custom_wall_enabled_" + scope
    if (sp!!.contains(key)) {
        return sp.getBoolean(key, false)
    }
    // Migrate existing custom wallpaper state automatically
    if (SCOPE_SCENE == scope) {
        return Scenes.isCustomWallpaperSelected(c) || Scenes.isFolderShuffleSelected(c)
    } else if (SCOPE_CLASSIC == scope) {
        val cw =
            c.getSharedPreferences("classic_prefs", Context.MODE_PRIVATE)!!.getInt(
                "classic_wall",
                0,
            )
        return cw == -1 || cw == -2
    }
    return false
}

internal fun CustomMedia.setCustomWallpaperEnabled(c: Context?, scope: String?, enabled: Boolean) {
    if (c == null || scope == null) return
    prefs(c)!!.edit()!!.putBoolean("custom_wall_enabled_" + scope, enabled)!!.apply()
    if (SCOPE_SCENE == scope) {
        if (enabled) {
            val sub = getCustomWallpaperSubMode(c, scope)
            if (sub == CUSTOM_MODE_FOLDER_SHUFFLE) {
                Scenes.setSelected(c, Scenes.FOLDER_SHUFFLE_ID)
            } else if (sub == CUSTOM_MODE_REDDIT) {
                Scenes.setSelected(c, Scenes.REDDIT_WALLPAPER_ID)
            } else {
                val activeSlot = getActiveCustomSlot(c, scope)
                Scenes.setSelected(c, Scenes.customSlotToId(activeSlot))
            }
        } else if (
            (Scenes.isCustomWallpaperSelected(c) ||
                Scenes.isFolderShuffleSelected(c) ||
                Scenes.isRedditWallpaperSelected(c))
        ) {
            Scenes.setSelected(c, 0)
        }
    } else if (SCOPE_CLASSIC == scope) {
        val cp = c.getSharedPreferences("classic_prefs", Context.MODE_PRIVATE)
        if (enabled) {
            val sub = getCustomWallpaperSubMode(c, scope)
            if (sub == CUSTOM_MODE_FOLDER_SHUFFLE) {
                cp!!.edit()!!.putInt("classic_wall", -2)!!.apply()
            } else if (sub == CUSTOM_MODE_REDDIT) {
                cp!!.edit()!!.putInt("classic_wall", -3)!!.apply()
            } else {
                cp!!.edit()!!.putInt("classic_wall", -1)!!.apply()
            }
        } else {
            val cur = cp!!.getInt("classic_wall", 0)
            if (cur < 0) cp.edit()!!.putInt("classic_wall", 0)!!.apply()
        }
    }
}

internal fun CustomMedia.getCustomWallpaperSubMode(c: Context?, scope: String?): Int {
    if (c == null || scope == null) return CUSTOM_MODE_SINGLE_MULTI
    val sp = prefs(c)
    val key = "custom_wall_submode_" + scope
    if (sp!!.contains(key)) {
        return sp.getInt(key, CUSTOM_MODE_SINGLE_MULTI)
    }
    if (SCOPE_SCENE == scope && Scenes.isFolderShuffleSelected(c)) {
        return CUSTOM_MODE_FOLDER_SHUFFLE
    }
    if (SCOPE_CLASSIC == scope) {
        val cw =
            c.getSharedPreferences("classic_prefs", Context.MODE_PRIVATE)!!.getInt(
                "classic_wall",
                0,
            )
        if (cw == -2) return CUSTOM_MODE_FOLDER_SHUFFLE
        if (cw == -3) return CUSTOM_MODE_REDDIT
    }
    return CUSTOM_MODE_SINGLE_MULTI
}

internal fun CustomMedia.setCustomWallpaperSubMode(c: Context?, scope: String?, mode: Int) {
    if (c == null || scope == null) return
    val m = Math.max(0, Math.min(2, mode))
    prefs(c)!!.edit()!!.putInt("custom_wall_submode_" + scope, m)!!.apply()
    if (isCustomWallpaperEnabled(c, scope)) {
        setCustomWallpaperEnabled(c, scope, true)
    }
}

internal fun CustomMedia.getCustomWallpaperModeLabel(c: Context?, scope: String?): String? {
    val m = getCustomWallpaperSubMode(c, scope)
    if (m == CUSTOM_MODE_FOLDER_SHUFFLE) {
        return I18n.resourceString(c, R.string.text_shuffle_folder_dc8ec3)
    } else if (m == CUSTOM_MODE_REDDIT) {
        return I18n.resourceString(c, R.string.text_reddit_wallpapers)
    }
    return I18n.resourceString(c, R.string.text_single_multi_wallpapers)
}

internal fun CustomMedia.sceneWallTsKey(slot: Int): String {
    val s = Math.max(1, slot)
    return if ((s == 1)) KEY_SCENE_WALL_TS else (KEY_SCENE_WALL_TS + "_" + s)
}

internal fun CustomMedia.sceneFgTsKey(slot: Int): String {
    val s = Math.max(1, slot)
    return if ((s == 1)) KEY_SCENE_FG_TS else (KEY_SCENE_FG_TS + "_" + s)
}

internal fun CustomMedia.setCustomSceneWallpaper(c: Context?, raw: Bitmap?): Boolean {
    return setCustomSceneWallpaper(c, 1, raw)
}

internal fun CustomMedia.setCustomSceneWallpaper(c: Context?, slot: Int, raw: Bitmap?): Boolean {
    if (c == null || raw == null) return false
    val s = Math.max(1, slot)
    val maxRes = isMaxResolutionWallpaperEnabled(c)
    val origFile = sceneWallOrigFile(c, s)
    savePickedOriginalIfPresent(c, origFile)
    val cropped = scaleCenterCropOrFit(raw, 1920, 1080, true)
    val f = sceneWallFile(c, s)
    try {
        FileOutputStream(f)
            .use({ fos ->
                cropped!!.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                fos.flush()
                var activeBmp = cropped
                if (maxRes) {
                    val bounds = getPreferredWallpaperBounds(c)
                    if (origFile.exists() && origFile.length() > 0) {
                        val decodedOrig = decodeBitmapFromFile(origFile, bounds[0], bounds[1])
                        if (decodedOrig != null) activeBmp = decodedOrig
                    } else if (
                        raw.getWidth() > cropped.getWidth() ||
                            raw.getHeight() > cropped.getHeight()
                    ) {
                        activeBmp = raw
                    }
                }
                val ts = System.currentTimeMillis()
                val curCount = getCustomSlotCount(c, SCOPE_SCENE)
                val ed = prefs(c)!!.edit()!!.putLong(sceneWallTsKey(s), ts)
                if (s > curCount) ed!!.putInt("custom_slot_count_" + SCOPE_SCENE, s)
                ed!!.apply()
                synchronized(cachedSceneWalls) {
                    cachedSceneWalls.put(s, activeBmp)
                    cachedSceneWallTs.put(s, ts)
                }
                return true
            })
    } catch (t: Throwable) {
        return false
    }
}

internal fun CustomMedia.addCustomWallpaperSlot(c: Context?, scope: String?, raw: Bitmap?): Int {
    if (c == null || raw == null) return 1
    var nextSlot = getCustomSlotCount(c, scope) + 1
    // Reuse any empty slot first
    for (i in 1 until nextSlot) {
        val exists =
            if (SCOPE_SCENE == scope) hasCustomSceneWallpaper(c, i)
            else hasCustomClassicWallpaper(c, i)
        if (!exists) {
            nextSlot = i
            break
        }
    }
    if (SCOPE_SCENE == scope) {
        setCustomSceneWallpaper(c, nextSlot, raw)
    } else {
        setCustomClassicWallpaper(c, nextSlot, raw)
    }
    setActiveCustomSlot(c, scope, nextSlot)
    return nextSlot
}

internal fun CustomMedia.removeCustomWallpaperSlot(c: Context?, scope: String?, slot: Int) {
    if (c == null || slot < 1) return
    val f = if (SCOPE_SCENE == scope) sceneWallFile(c, slot) else classicWallFile(c, slot)
    if (f.exists()) f.delete()
    val origF =
        if (SCOPE_SCENE == scope) sceneWallOrigFile(c, slot) else classicWallOrigFile(c, slot)
    if (origF.exists()) origF.delete()
    if (SCOPE_SCENE == scope) {
        synchronized(cachedSceneWalls) {
            cachedSceneWalls.remove(slot)
            cachedSceneWallTs.remove(slot)
        }
        clearCustomSceneForeground(c, slot)
    } else {
        synchronized(cachedClassicWalls) {
            cachedClassicWalls.remove(slot)
            cachedClassicWallTsMap.remove(slot)
        }
        if (slot == 1) {
            cachedClassicWall = null
            cachedClassicWallTs = -1L
        }
    }
    // Recalculate highest existing slot
    val count = getCustomSlotCount(c, scope)
    var highest = 0
    for (i in 1..count) {
        val ex =
            if (SCOPE_SCENE == scope) hasCustomSceneWallpaper(c, i)
            else hasCustomClassicWallpaper(c, i)
        if (ex) highest = i
    }
    prefs(c)!!.edit()!!.putInt("custom_slot_count_" + scope!!, highest)!!.apply()
    if (getActiveCustomSlot(c, scope) == slot && highest > 0) {
        for (i in 1..highest) {
            val ex =
                if (SCOPE_SCENE == scope) hasCustomSceneWallpaper(c, i)
                else hasCustomClassicWallpaper(c, i)
            if (ex) {
                setActiveCustomSlot(c, scope, i)
                break
            }
        }
    }
}

internal fun CustomMedia.getCustomSceneWallpaper(c: Context?, reqW: Int, reqH: Int): Bitmap? {
    return getCustomSceneWallpaper(c, 1, reqW, reqH)
}

internal fun CustomMedia.getCustomSceneWallpaper(c: Context?, slot: Int, reqW: Int, reqH: Int): Bitmap? {
    if (c == null) return null
    val s = Math.max(1, slot)
    val ts = getCustomSceneTimestamp(c, s)
    synchronized(cachedSceneWalls) {
        val cached = cachedSceneWalls.get(s)
        val cTs = cachedSceneWallTs.get(s)
        if (cached != null && !cached.isRecycled() && cTs != null && cTs == ts) {
            return cached
        }
    }
    val maxRes = isMaxResolutionWallpaperEnabled(c)
    val f = sceneWallFile(c, s)
    val orig = sceneWallOrigFile(c, s)
    val source = if ((maxRes && orig.exists() && orig.length() > 0)) orig else f
    if (!source.exists() || source.length() == 0L) return null
    try {
        val bounds = getPreferredWallpaperBounds(c)
        val targetW = if (maxRes) Math.max(bounds[0], reqW) else Math.max(1280, reqW)
        val targetH = if (maxRes) Math.max(bounds[1], reqH) else Math.max(720, reqH)
        val b = decodeBitmapFromFile(source, targetW, targetH)
        if (b != null) {
            synchronized(cachedSceneWalls) {
                cachedSceneWalls.put(s, b)
                cachedSceneWallTs.put(s, ts)
            }
        }
        return b
    } catch (t: Throwable) {
        return null
    }
}

internal fun CustomMedia.hasCustomSceneForeground(c: Context?, slot: Int): Boolean {
    if (c == null) return false
    val f = sceneFgFile(c, slot)
    return f.exists() && f.length() > 0
}

internal fun CustomMedia.getCustomSceneForegroundTimestamp(c: Context?, slot: Int): Long {
    return prefs(c!!)!!.getLong(sceneFgTsKey(slot), 0L)
}

internal fun CustomMedia.setCustomSceneForeground(c: Context?, slot: Int, raw: Bitmap?): Boolean {
    if (c == null || raw == null) return false
    val s = Math.max(1, slot)
    val cropped = scaleCenterCropOrFit(raw, 1920, 1080, true)
    val f = sceneFgFile(c, s)
    try {
        FileOutputStream(f)
            .use({ fos ->
                cropped!!.compress(Bitmap.CompressFormat.PNG, 100, fos)
                fos.flush()
                val ts = System.currentTimeMillis()
                prefs(c)!!.edit()!!.putLong(sceneFgTsKey(s), ts)!!.apply()
                synchronized(cachedSceneFgs) {
                    cachedSceneFgs.put(s, cropped)
                    cachedSceneFgTs.put(s, ts)
                }
                return true
            })
    } catch (t: Throwable) {
        return false
    }
}

internal fun CustomMedia.clearCustomSceneForeground(c: Context?, slot: Int) {
    if (c == null) return
    val s = Math.max(1, slot)
    val f = sceneFgFile(c, s)
    if (f.exists()) f.delete()
    prefs(c)!!.edit()!!.putLong(sceneFgTsKey(s), System.currentTimeMillis())!!.apply()
    synchronized(cachedSceneFgs) {
        cachedSceneFgs.remove(s)
        cachedSceneFgTs.remove(s)
    }
}

internal fun CustomMedia.getCustomSceneForeground(c: Context?, slot: Int, reqW: Int, reqH: Int): Bitmap? {
    if (c == null) return null
    val s = Math.max(1, slot)
    val f = sceneFgFile(c, s)
    if (!f.exists() || f.length() == 0L) return null
    val ts = getCustomSceneForegroundTimestamp(c, s)
    synchronized(cachedSceneFgs) {
        val cached = cachedSceneFgs.get(s)
        val cTs = cachedSceneFgTs.get(s)
        if (cached != null && !cached.isRecycled() && cTs != null && cTs == ts) {
            return cached
        }
    }
    try {
        val maxRes = isMaxResolutionWallpaperEnabled(c)
        val bounds = getPreferredWallpaperBounds(c)
        val targetW = if (maxRes) Math.max(bounds[0], reqW) else Math.max(1280, reqW)
        val targetH = if (maxRes) Math.max(bounds[1], reqH) else Math.max(720, reqH)
        val b = decodeBitmapFromFile(f, targetW, targetH)
        if (b != null) {
            synchronized(cachedSceneFgs) {
                cachedSceneFgs.put(s, b)
                cachedSceneFgTs.put(s, ts)
            }
        }
        return b
    } catch (t: Throwable) {
        return null
    }
}

internal fun CustomMedia.setCustomClassicWallpaper(c: Context?, raw: Bitmap?): Boolean {
    return setCustomClassicWallpaper(c, getActiveCustomSlot(c, SCOPE_CLASSIC), raw)
}

internal fun CustomMedia.setCustomClassicWallpaper(c: Context?, slot: Int, raw: Bitmap?): Boolean {
    if (c == null || raw == null) return false
    val s = Math.max(1, slot)
    val maxRes = isMaxResolutionWallpaperEnabled(c)
    val origFile = classicWallOrigFile(c, s)
    savePickedOriginalIfPresent(c, origFile)
    val cropped = scaleCenterCropOrFit(raw, 1920, 1080, true)
    val f = classicWallFile(c, s)
    try {
        FileOutputStream(f)
            .use({ fos ->
                cropped!!.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                fos.flush()
                var activeBmp = cropped
                if (maxRes) {
                    val bounds = getPreferredWallpaperBounds(c)
                    if (origFile.exists() && origFile.length() > 0) {
                        val decodedOrig = decodeBitmapFromFile(origFile, bounds[0], bounds[1])
                        if (decodedOrig != null) activeBmp = decodedOrig
                    } else if (
                        raw.getWidth() > cropped.getWidth() ||
                            raw.getHeight() > cropped.getHeight()
                    ) {
                        activeBmp = raw
                    }
                }
                val ts = System.currentTimeMillis()
                val curCount = getCustomSlotCount(c, SCOPE_CLASSIC)
                val ed = prefs(c)!!.edit()!!.putLong(classicWallTsKey(s), ts)
                if (s > curCount) ed!!.putInt("custom_slot_count_" + SCOPE_CLASSIC, s)
                ed!!.apply()
                synchronized(cachedClassicWalls) {
                    cachedClassicWalls.put(s, activeBmp)
                    cachedClassicWallTsMap.put(s, ts)
                }
                if (s == 1) {
                    cachedClassicWall = activeBmp
                    cachedClassicWallTs = ts
                }
                return true
            })
    } catch (t: Throwable) {
        return false
    }
}

internal fun CustomMedia.hasCustomLockWallpaper(c: Context?): Boolean {
    if (c == null) return false
    val f = lockWallFile(c)
    return f.exists() && f.length() > 0
}

internal fun CustomMedia.setCustomLockWallpaper(c: Context?, raw: Bitmap?): Boolean {
    if (c == null || raw == null) return false
    val maxRes = isMaxResolutionWallpaperEnabled(c)
    val origFile = lockWallOrigFile(c)
    savePickedOriginalIfPresent(c, origFile)
    val cropped = scaleCenterCropOrFit(raw, 1920, 1080, true)
    val f = lockWallFile(c)
    try {
        FileOutputStream(f)
            .use({ fos ->
                cropped!!.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                fos.flush()
                var activeBmp = cropped
                if (maxRes) {
                    val bounds = getPreferredWallpaperBounds(c)
                    if (origFile.exists() && origFile.length() > 0) {
                        val decodedOrig = decodeBitmapFromFile(origFile, bounds[0], bounds[1])
                        if (decodedOrig != null) activeBmp = decodedOrig
                    } else if (
                        raw.getWidth() > cropped.getWidth() ||
                            raw.getHeight() > cropped.getHeight()
                    ) {
                        activeBmp = raw
                    }
                }
                val ts = System.currentTimeMillis()
                prefs(c)!!.edit()!!.putLong("lock_wall_ts", ts)!!.apply()
                cachedLockWall = activeBmp
                cachedLockWallTs = ts
                return true
            })
    } catch (t: Throwable) {
        return false
    }
}

internal fun CustomMedia.getCustomLockWallpaper(c: Context?, reqW: Int, reqH: Int): Bitmap? {
    if (c == null) return null
    if (!isMaxResolutionWallpaperEnabled(c)) {
        return getCustomLockWallpaper(c)
    }
    val ts = prefs(c)!!.getLong("lock_wall_ts", 0L)
    if (cachedLockWall != null && !cachedLockWall!!.isRecycled() && cachedLockWallTs == ts) {
        return cachedLockWall
    }
    val orig = lockWallOrigFile(c)
    val f = lockWallFile(c)
    val source = if ((orig.exists() && orig.length() > 0)) orig else f
    if (!source.exists() || source.length() == 0L) return null
    try {
        val bounds = getPreferredWallpaperBounds(c)
        val b =
            decodeBitmapFromFile(source, Math.max(bounds[0], reqW), Math.max(bounds[1], reqH))
        if (b != null) {
            cachedLockWall = b
            cachedLockWallTs = ts
        }
        return b
    } catch (t: Throwable) {
        return null
    }
}

internal fun CustomMedia.getCustomLockWallpaper(c: Context?): Bitmap? {
    if (c == null) return null
    if (isMaxResolutionWallpaperEnabled(c)) {
        val bounds = getPreferredWallpaperBounds(c)
        return getCustomLockWallpaper(c, bounds[0], bounds[1])
    }
    val ts = prefs(c)!!.getLong("lock_wall_ts", 0L)
    if (cachedLockWall != null && !cachedLockWall!!.isRecycled() && cachedLockWallTs == ts) {
        return cachedLockWall
    }
    val f = lockWallFile(c)
    if (!f.exists() || f.length() == 0L) return null
    try {
        val b = decodeBitmapFromFile(f, 1280, 720)
        if (b != null) {
            cachedLockWall = b
            cachedLockWallTs = ts
        }
        return b
    } catch (t: Throwable) {
        return null
    }
}

internal fun CustomMedia.downloadWallpaperBytes(urlStr: String?): ByteArray? {
    var conn: java.net.HttpURLConnection? = null
    try {
        conn = java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection?
        conn!!.setInstanceFollowRedirects(true)
        conn.setConnectTimeout(8000)
        conn.setReadTimeout(12000)
        conn.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36",
        )
        val data: ByteArray?
        conn.getInputStream()!!.use({ `in` -> data = Suggestions.readAll(`in`) })
        return if ((data != null && data.size >= 1024)) data else null
    } catch (t: Throwable) {
        return null
    } finally {
        if (conn != null) conn.disconnect()
    }
}

internal fun CustomMedia.decodeDownloadedWallpaperBytes(c: Context?, data: ByteArray?): Bitmap? {
    if (data == null || data.size < 1024) return null
    try {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val maxRes = isMaxResolutionWallpaperEnabled(c)
        val maxDim = if (maxRes) getPreferredWallpaperBounds(c) else intArrayOf(2560, 1440)
        var sample = 1
        if (maxRes) {
            while (
                (bounds.outWidth / (sample * 2) >= maxDim[0] &&
                    bounds.outHeight / (sample * 2) >= maxDim[1])
            ) {
                sample *= 2
            }
            while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) {
                sample *= 2
            }
        } else {
            while (
                bounds.outWidth / sample > maxDim[0] || bounds.outHeight / sample > maxDim[1]
            ) {
                sample *= 2
            }
        }
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
        return BitmapFactory.decodeByteArray(data, 0, data.size, opts)
    } catch (t: Throwable) {
        return null
    }
}
