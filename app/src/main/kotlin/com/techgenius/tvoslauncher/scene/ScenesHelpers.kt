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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.Scenes.Spec
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.isMaxResolutionWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.prefs
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.HashMap
import java.util.Locale

internal fun Scenes.customId(slot: Int): String {
    val s = Math.max(1, slot)
    return if (s == 1) CUSTOM_ID else ("custom_" + s)
}

internal fun Scenes.customSlotToId(slot: Int): String? {
    return customId(slot)
}

internal fun Scenes.customSlotFromId(id: String?): Int {
    if (id == null) return 0
    if (CUSTOM_ID == id) return 1
    if (id.startsWith("custom_")) {
        try {
            return Math.max(1, Integer.parseInt(id.substring("custom_".length)))
        } catch (ignored: NumberFormatException) {}
    }
    return 0
}

internal fun Scenes.isCustomId(id: String?): Boolean {
    if (id == null) return false
    val base = baseSceneId(id)
    return (customSlotFromId(base) > 0 ||
        FOLDER_SHUFFLE_ID == base ||
        REDDIT_WALLPAPER_ID == base ||
        LOCK_CUSTOM_ID == base ||
        LOCK_FOLDER_SHUFFLE_ID == base ||
        base.startsWith("photo:") ||
        base.startsWith("grad:"))
}

internal fun Scenes.setSelected(c: Context?, idOrIdx: Any?) {
    if (c == null || idOrIdx == null) return
    if (idOrIdx is Int) {
        val idx = (idOrIdx as Int?)!!
        if (idx >= 0 && idx < ALL.size) {
            prefs(c)!!.edit()!!.putString("prefer_scene_id", ALL[idx]!!.id)!!.apply()
        }
    } else {
        val id = (idOrIdx).toString()
        val enabled = ArrayList<String?>(getEnabledSceneIdsRaw(c))
        if (!enabled.contains(id)) enabled.add(id)
        val sb = StringBuilder()
        for (i in enabled.indices) {
            if (i > 0) sb.append(',')
            sb.append(enabled.get(i))
        }
        prefs(c)!!
            .edit()!!
            .putString("scene_enabled", sb.toString())!!
            .putString("prefer_scene_id", id)!!
            .apply()
    }
}

internal fun Scenes.byId(rawId: String?): Spec? {
    val id = baseSceneId(rawId)
    val cSlot = customSlotFromId(id)
    if (cSlot > 0) {
        if (cSlot <= CUSTOM_SPECS.size) return CUSTOM_SPECS[cSlot - 1]
        return Spec(
            customId(cSlot),
            R.string.scene_custom_number_fallback,
            null,
            null,
            null,
            false,
            false,
            false,
            68f,
            190f,
            48f,
            45f,
            52f,
            false,
        )
    }
    if (FOLDER_SHUFFLE_ID == id) return FOLDER_SHUFFLE_SPEC
    if (REDDIT_WALLPAPER_ID == id) return REDDIT_WALLPAPER_SPEC
    if (LOCK_CUSTOM_ID == id) return LOCK_CUSTOM_SPEC
    if (LOCK_FOLDER_SHUFFLE_ID == id) return LOCK_FOLDER_SHUFFLE_SPEC
    if (id.startsWith("photo:")) {
        val file = id.substring("photo:".length)
        for (row in CLASSIC_PHOTOS) {
            if (row!!.id == file) {
                return Spec(
                    id,
                    row.titleResource,
                    "backgrounds/" + file,
                    null,
                    null,
                    false,
                    false,
                    false,
                    68f,
                    190f,
                    48f,
                    45f,
                    52f,
                    false,
                )
            }
        }
    }
    if (id.startsWith("grad:")) {
        for (row in CLASSIC_GRADIENTS) {
            if (row!!.id == id) {
                return Spec(
                    id,
                    row.titleResource,
                    null,
                    null,
                    null,
                    false,
                    false,
                    false,
                    68f,
                    190f,
                    48f,
                    45f,
                    52f,
                    false,
                )
            }
        }
    }
    for (s in ALL) {
        if (s!!.id == id) return s
    }
    return ALL[0]
}

internal fun Scenes.createGradientBitmap(gradId: String?, w: Int, h: Int): Bitmap? {
    val cols: IntArray?
    if ("grad:midnight" == gradId) {
        cols = intArrayOf(-0xf8f7f1, -0xf1ecda, -0xf9f8f5)
    } else if ("grad:ocean" == gradId) {
        cols = intArrayOf(-0xfae7dc, -0xf4cab3, -0xf8e4d5)
    } else if ("grad:sunset" == gradId) {
        cols = intArrayOf(-0xdcf1dc, -0xc1e7d8, -0xeaf1e2)
    } else if ("grad:graphite" == gradId) {
        cols = intArrayOf(-0xebeae7, -0xdddbd5, -0xf2f1ef)
    } else {
        cols = intArrayOf(-0xf1e9d7, -0xe1eacb, -0xf4e3d8)
    }
    val bmp = Bitmap.createBitmap(Math.max(64, w), Math.max(64, h), Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.setShader(
        LinearGradient(
            0f,
            0f,
            w.toFloat(),
            h.toFloat(),
            cols,
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
    )
    cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    return bmp
}

internal fun Scenes.prefs(c: Context): SharedPreferences? {
    return c.getSharedPreferences("settings", Context.MODE_PRIVATE)
}

internal fun Scenes.getLook(c: Context?): String? {
    return prefs(c!!)!!.getString("look_mode", LOOK_SCENES)
}

internal fun Scenes.setLook(c: Context?, look: String?) {
    prefs(c!!)!!
        .edit()!!
        .putString("look_mode", if (LOOK_CLASSIC == look) LOOK_CLASSIC else LOOK_SCENES)!!
        .apply()
}

internal fun Scenes.isShowGreetingEnabled(c: Context?): Boolean {
    if (c == null) return true
    return prefs(c)!!.getBoolean("show_greeting_line", true)
}

internal fun Scenes.setShowGreetingEnabled(c: Context?, enabled: Boolean) {
    if (c == null) return
    prefs(c)!!.edit()!!.putBoolean("show_greeting_line", enabled)!!.apply()
}

internal fun Scenes.getStaySeconds(c: Context?): Int {
    val p = prefs(c!!)
    if (!p!!.getBoolean("scene_seconds_default_60", false)) {
        val ed = p.edit()!!.putBoolean("scene_seconds_default_60", true)
        if (!p.contains("scene_seconds") || p.getInt("scene_seconds", 20) == 20) {
            ed!!.putInt("scene_seconds", 60)
        }
        ed!!.apply()
    }
    val s = p.getInt("scene_seconds", 60)
    return if (s >= 5) s else 60
}

internal fun Scenes.cycleStaySeconds(c: Context?): Int {
    val cur = getStaySeconds(c)
    var next = STAY_OPTIONS[0]
    for (i in STAY_OPTIONS.indices) {
        if (STAY_OPTIONS[i] == cur) {
            next = STAY_OPTIONS[(i + 1) % STAY_OPTIONS.size]
            break
        }
    }
    prefs(c!!)!!.edit()!!.putInt("scene_seconds", next)!!.apply()
    return next
}

@Throws(java.io.IOException::class)
internal fun Scenes.openAssetStream(c: Context, assetPath: String?): InputStream {
    try {
        return c.getAssets()!!.open(assetPath!!)
    } catch (e: java.io.IOException) {
        if (assetPath!!.lowercase(Locale.US).endsWith(".jpg")) {
            val webpPath = assetPath.substring(0, assetPath.length - 4) + ".webp"
            try {
                return c.getAssets()!!.open(webpPath)
            } catch (ignored: java.io.IOException) {}
        }
        return c.getAssets()!!.open(assetPath.replace('/', '\\'))
    }
}

internal fun Scenes.loadAssetBitmap(c: Context?, assetPath: String?, reqW: Int, reqH: Int): Bitmap? {
    if (assetPath == null) return null
    try {
        openAssetStream(c!!, assetPath)
            .use({ isBounds ->
                val opts = BitmapFactory.Options()
                opts.inJustDecodeBounds = true
                BitmapFactory.decodeStream(isBounds, null, opts)
                opts.inSampleSize = 1
                while (
                    (opts.outWidth / (opts.inSampleSize * 2) >= reqW &&
                        opts.outHeight / (opts.inSampleSize * 2) >= reqH)
                ) {
                    opts.inSampleSize *= 2
                }
                opts.inJustDecodeBounds = false
                val lower = assetPath.lowercase(Locale.US)
                val isOpaqueBg =
                    (lower.endsWith(".jpg") ||
                        lower.endsWith(".jpeg") ||
                        (lower.endsWith(".webp") && !lower.contains("-fg.")))
                val maxRes = CustomMedia.isMaxResolutionWallpaperEnabled(c)
                opts.inPreferredConfig =
                    if ((isOpaqueBg && !maxRes)) Bitmap.Config.RGB_565
                    else Bitmap.Config.ARGB_8888
                openAssetStream(c, assetPath)
                    .use({ `is` ->
                        return BitmapFactory.decodeStream(`is`, null, opts)
                    })
            })
    } catch (e: Exception) {
        return null
    }
}

internal fun Scenes.isFolderShuffleSelected(c: Context?): Boolean {
    if (c == null) return false
    return getEnabledSceneIdsRaw(c).contains(FOLDER_SHUFFLE_ID)
}

internal fun Scenes.getDockScalePercent(c: Context?): Int {
    if (c == null) return 100
    val pct = prefs(c)!!.getInt("dock_scale_pct", 100)
    return Math.max(50, Math.min(150, pct))
}

internal fun Scenes.setDockScalePercent(c: Context?, pct: Int) {
    if (c == null) return
    val clamped = Math.max(50, Math.min(150, pct))
    prefs(c)!!.edit()!!.putInt("dock_scale_pct", clamped)!!.apply()
}

internal fun Scenes.getDockRows(c: Context?): Int {
    if (c == null) return 1
    val rows = prefs(c)!!.getInt("dock_rows", 1)
    return Math.max(1, Math.min(3, rows))
}

internal fun Scenes.setDockRows(c: Context?, rows: Int) {
    if (c == null) return
    val clamped = Math.max(1, Math.min(3, rows))
    prefs(c)!!.edit()!!.putInt("dock_rows", clamped)!!.apply()
}

internal fun Scenes.cycleDockRows(c: Context?): Int {
    val cur = getDockRows(c)
    val next = (cur % 3) + 1
    setDockRows(c, next)
    return next
}

internal fun Scenes.dockRowsLabel(c: Context?): String {
    val r = getDockRows(c)
    return r.toString() +
        " " +
        I18n.resourceString(c, if (r == 1) R.string.unit_row_one else R.string.unit_row_other)
}

internal fun Scenes.getAppDockRow(c: Context?, appKey: String?): Int {
    if (c == null || appKey == null || appKey.isEmpty()) return 0
    val r = Profiles.homePrefs(c)!!.getInt(PREFIX_APP_DOCK_ROW + appKey, 0)
    return Math.max(0, Math.min(2, r))
}

internal fun Scenes.setAppDockRow(c: Context?, appKey: String?, row: Int) {
    if (c == null || appKey == null || appKey.isEmpty()) return
    val clamped = Math.max(0, Math.min(2, row))
    val ed = Profiles.homePrefs(c)!!.edit()
    if (clamped == 0) {
        ed!!.remove(PREFIX_APP_DOCK_ROW + appKey)
    } else {
        ed!!.putInt(PREFIX_APP_DOCK_ROW + appKey, clamped)
    }
    ed.apply()
}

internal fun Scenes.clearAllAppDockRows(c: Context?) {
    if (c == null) return
    val sp = Profiles.homePrefs(c)
    val ed = sp!!.edit()
    var any = false
    for (k in sp.getAll()!!.keys) {
        if (k != null && k.startsWith(PREFIX_APP_DOCK_ROW)) {
            ed!!.remove(k)
            any = true
        }
    }
    if (any) ed!!.apply()
}

internal fun Scenes.getDockScaleFactor(c: Context?): Float {
    return getDockScalePercent(c) / 100f
}

internal fun Scenes.dockScaleLabel(c: Context?): String {
    val pct = getDockScalePercent(c)
    val diff = pct - 100
    if (diff == 0) {
        return "100% (" + I18n.resourceString(c, R.string.text_default) + ")"
    } else if (diff > 0) {
        return pct.toString() + "% (+" + diff + "%)"
    } else {
        return pct.toString() + "% (" + diff + "%)"
    }
}

internal fun Scenes.isClassicCompactDockEnabled(c: Context?): Boolean {
    return c != null && prefs(c)!!.getBoolean("classic_compact_dock", false)
}

internal fun Scenes.setClassicCompactDockEnabled(c: Context?, enabled: Boolean) {
    if (c == null) return
    prefs(c)!!.edit()!!.putBoolean("classic_compact_dock", enabled)!!.apply()
}

/** The small app-name bubble above the focused Night Scenes dock icon. On by default. */
internal fun Scenes.isDockNamesShown(c: Context?): Boolean {
    return prefs(c!!)!!.getBoolean("dock_names", true)
}

internal fun Scenes.setDockNamesShown(c: Context?, shown: Boolean) {
    prefs(c!!)!!.edit()!!.putBoolean("dock_names", shown)!!.apply()
}

internal fun Scenes.getStayIntervalLabel(c: Context?): String {
    val sec = getStaySeconds(c)
    if (sec >= 60 && sec % 60 == 0) {
        val mins = sec / 60
        return mins.toString() +
            " " +
            I18n.resourceString(
                c,
                if (mins == 1) R.string.unit_minute_one else R.string.unit_minute_other,
            )
    }
    return sec.toString() + " " + I18n.resourceString(c, R.string.text_seconds_344f8a)
}
