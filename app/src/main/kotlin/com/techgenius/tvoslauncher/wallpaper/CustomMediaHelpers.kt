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
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.customSlotToId
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.setSelected
import com.techgenius.tvoslauncher.service.syncVolumeHoldFix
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

internal fun CustomMedia.prefs(c: Context): SharedPreferences? {
    return c.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
}

/**
 * Crops away transparent outer padding (and soft drop-shadow fringes on PNG icons) so the
 * actual icon artwork fills the bounding box edge-to-edge.
 */
internal fun CustomMedia.trimTransparentPadding(src: Bitmap?): Bitmap? {
    if (src == null || src.isRecycled()) return src
    val w = src.getWidth()
    val h = src.getHeight()
    if (w <= 4 || h <= 4) return src
    try {
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // First pass: trim soft drop shadows too (alpha >= 200)
        var box = findAlphaBounds(pixels, w, h, 200)
        if (box == null) {
            // Fallback pass for semi-transparent icons (alpha >= 32)
            box = findAlphaBounds(pixels, w, h, 32)
        }
        if (box == null) return src
        val bw = box[2] - box[0] + 1
        val bh = box[3] - box[1] + 1
        if (bw <= 0 || bh <= 0 || (bw == w && bh == h)) return src
        return Bitmap.createBitmap(src, box[0], box[1], bw, bh)
    } catch (t: Throwable) {
        return src
    }
}

internal fun CustomMedia.findAlphaBounds(pixels: IntArray?, w: Int, h: Int, minAlpha: Int): IntArray? {
    var minX = w
    var minY = h
    var maxX = -1
    var maxY = -1
    for (y in 0 until h) {
        val rowOff = y * w
        for (x in 0 until w) {
            val a = (pixels!![rowOff + x].ushr(24)) and 0xFF
            if (a >= minAlpha) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
    }
    if (maxX < minX || maxY < minY) return null
    return intArrayOf(minX, minY, maxX, maxY)
}

internal fun CustomMedia.sampleDominantEdgeColor(bmp: Bitmap): Int {
    val w = bmp.getWidth()
    val h = bmp.getHeight()
    if (w <= 0 || h <= 0) return 0
    var rSum: Long = 0
    var gSum: Long = 0
    var bSum: Long = 0
    var count: Long = 0
    val insetX = Math.max(1, Math.round(w * 0.08f))
    val insetY = Math.max(1, Math.round(h * 0.08f))
    val stepX = Math.max(1, w / 16)
    val stepY = Math.max(1, h / 16)
    var x = insetX
    while (x < w - insetX) {
        val pTop = bmp.getPixel(x, insetY)
        if (((pTop.ushr(24)) and 0xFF) >= 200) {
            rSum += ((pTop shr 16) and 0xFF).toLong()
            gSum += ((pTop shr 8) and 0xFF).toLong()
            bSum += (pTop and 0xFF).toLong()
            count++
        }
        val pBot = bmp.getPixel(x, h - 1 - insetY)
        if (((pBot.ushr(24)) and 0xFF) >= 200) {
            rSum += ((pBot shr 16) and 0xFF).toLong()
            gSum += ((pBot shr 8) and 0xFF).toLong()
            bSum += (pBot and 0xFF).toLong()
            count++
        }
        x += stepX
    }
    var y = insetY
    while (y < h - insetY) {
        val pLeft = bmp.getPixel(insetX, y)
        if (((pLeft.ushr(24)) and 0xFF) >= 200) {
            rSum += ((pLeft shr 16) and 0xFF).toLong()
            gSum += ((pLeft shr 8) and 0xFF).toLong()
            bSum += (pLeft and 0xFF).toLong()
            count++
        }
        val pRight = bmp.getPixel(w - 1 - insetX, y)
        if (((pRight.ushr(24)) and 0xFF) >= 200) {
            rSum += ((pRight shr 16) and 0xFF).toLong()
            gSum += ((pRight shr 8) and 0xFF).toLong()
            bSum += (pRight and 0xFF).toLong()
            count++
        }
        y += stepY
    }
    if (count == 0L) return 0
    return (-0x1000000 or
        ((rSum / count).toInt() shl 16) or
        ((gSum / count).toInt() shl 8) or
        (bSum / count).toInt())
}

internal fun CustomMedia.savePickedOriginalIfPresent(c: Context?, dest: File?) {
    if (c == null || dest == null) return
    val srcFile = pendingPickedFile
    val srcUri = pendingPickedUri
    if (srcFile != null && srcFile.exists() && srcFile.isFile()) {
        try {
            FileInputStream(srcFile)
                .use({ fis ->
                    FileOutputStream(dest)
                        .use({ fos ->
                            copyStream(fis, fos, 32 * 1024 * 1024)
                            fos.flush()
                        })
                })
        } catch (ignored: Throwable) {
            if (dest.exists()) dest.delete()
        }
    } else if (srcUri != null) {
        try {
            c.getContentResolver()!!
                .openInputStream(srcUri)!!
                .use({ `is` ->
                    FileOutputStream(dest)
                        .use({ fos ->
                            if (`is` != null) {
                                copyStream(`is`, fos, 32 * 1024 * 1024)
                                fos.flush()
                            } else if (dest.exists()) {
                                dest.delete()
                            }
                        })
                })
        } catch (ignored: Throwable) {
            if (dest.exists()) dest.delete()
        }
    } else if (dest.exists()) {
        dest.delete()
    }
}

@Throws(Exception::class)
internal fun CustomMedia.copyStream(`is`: InputStream, fos: FileOutputStream?, maxBytes: Int) {
    val buf = ByteArray(16384)
    var total = 0
    var r: Int
    while (`is`.read(buf).also { r = it } > 0) {
        total += r
        if (total > maxBytes) throw IllegalStateException("File exceeds limit")
        fos!!.write(buf, 0, r)
    }
}

internal fun CustomMedia.getActiveCustomSlot(c: Context?, scope: String?): Int {
    if (c == null || scope == null) return 1
    return Math.max(1, prefs(c)!!.getInt("custom_active_slot_" + scope, 1))
}

internal fun CustomMedia.setActiveCustomSlot(c: Context?, scope: String?, slot: Int) {
    if (c == null || scope == null) return
    val s = Math.max(1, slot)
    prefs(c)!!.edit()!!.putInt("custom_active_slot_" + scope, s)!!.apply()
    if (
        (SCOPE_SCENE == scope &&
            isCustomWallpaperEnabled(c, scope) &&
            getCustomWallpaperSubMode(c, scope) == CUSTOM_MODE_SINGLE_MULTI)
    ) {
        Scenes.setSelected(c, Scenes.customSlotToId(s))
    }
}

internal fun CustomMedia.getCustomSlotCount(c: Context?, scope: String?): Int {
    if (c == null || scope == null) return 0
    val stored = prefs(c)!!.getInt("custom_slot_count_" + scope, -1)
    if (stored >= 0) return stored
    // Migrate existing slots on disk
    var maxFound = 0
    if (SCOPE_SCENE == scope) {
        for (i in 1..20) {
            if (hasCustomSceneWallpaper(c, i)) maxFound = i
        }
    } else if (SCOPE_CLASSIC == scope) {
        if (hasCustomClassicWallpaper(c, 1)) maxFound = 1
    }
    prefs(c)!!.edit()!!.putInt("custom_slot_count_" + scope, maxFound)!!.apply()
    return maxFound
}

internal fun CustomMedia.scaleCenterCropOrFit(
    src: Bitmap,
    targetW: Int,
    targetH: Int,
    centerCrop: Boolean,
): Bitmap? {
    val sw = src.getWidth()
    val sh = src.getHeight()
    if (sw <= 0 || sh <= 0) return src
    if (centerCrop) {
        val scale = Math.max(targetW / sw.toFloat(), targetH / sh.toFloat())
        val dw = sw * scale
        val dh = sh * scale
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val dx = (targetW - dw) * 0.5f
        val dy = (targetH - dh) * 0.5f
        c.drawBitmap(src, null, RectF(dx, dy, dx + dw, dy + dh), p)
        return out
    } else {
        if (sw <= targetW && sh <= targetH) {
            return src.copy(Bitmap.Config.ARGB_8888, false)
        }
        val scale = Math.min(targetW / sw.toFloat(), targetH / sh.toFloat())
        val nw = Math.max(1, Math.round(sw * scale))
        val nh = Math.max(1, Math.round(sh * scale))
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }
}

// ---------------------------------------------------------------- Image & .ICO Decoding

internal fun CustomMedia.decodeImageOrIco(file: File?, maxW: Int, maxH: Int): Bitmap? {
    if (file == null || !file.exists() || !file.isFile()) return null
    val name = file.getName().lowercase(Locale.US)
    if (name.endsWith(".ico")) {
        try {
            val bytes = readFileBytes(file, 16 * 1024 * 1024)
            val ico = decodeIcoBytes(bytes)
            if (ico != null) return ico
        } catch (ignored: Throwable) {}
    }
    val b = decodeBitmapFromFile(file, maxW, maxH)
    if (b != null) return b
    // Fallback: try ICO parser in case extension was wrong or BitmapFactory failed on .ico
    try {
        val bytes = readFileBytes(file, 16 * 1024 * 1024)
        return decodeIcoBytes(bytes)
    } catch (t: Throwable) {
        return null
    }
}

internal fun CustomMedia.decodeImageOrIcoFromUri(c: Context?, uri: Uri?, maxW: Int, maxH: Int): Bitmap? {
    if (c == null || uri == null) return null
    try {
        c.getContentResolver()!!
            .openInputStream(uri)!!
            .use({ `is` ->
                if (`is` == null) return null
                val bytes = readStreamBytes(`is`, 20 * 1024 * 1024)
                if (bytes == null || bytes.size == 0) return null
                val ico = decodeIcoBytes(bytes)
                if (ico != null) return ico
                val bounds = BitmapFactory.Options()
                bounds.inJustDecodeBounds = true
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (
                    bounds.outWidth / (sample * 2) >= maxW &&
                        bounds.outHeight / (sample * 2) >= maxH
                ) {
                    sample *= 2
                }
                while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options()
                opts.inSampleSize = sample
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            })
    } catch (t: Throwable) {
        return null
    }
}

@Throws(Exception::class)
internal fun CustomMedia.readStreamBytes(`is`: InputStream, maxBytes: Int): ByteArray {
    val bos = ByteArrayOutputStream()
    val buf = ByteArray(16384)
    var total = 0
    var r: Int
    while (`is`.read(buf).also { r = it } > 0) {
        total += r
        if (total > maxBytes) break
        bos.write(buf, 0, r)
    }
    return bos.toByteArray()
}

/**
 * Pure-Java Windows .ICO decoder: picks the highest-resolution directory entry and decodes
 * either embedded PNG data or BMP DIB (32-bit BGRA, 24-bit BGR, 8-bit / 4-bit / 1-bit
 * paletted).
 */
internal fun CustomMedia.decodeIcoBytes(data: ByteArray?): Bitmap? {
    if (data == null || data.size < 22) return null
    val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN!!)
    val reserved = buf.getShort(0).toInt() and 0xFFFF
    val type = buf.getShort(2).toInt() and 0xFFFF
    val count = buf.getShort(4).toInt() and 0xFFFF
    if (reserved != 0 || (type != 1 && type != 2) || count <= 0 || count > 256) {
        return null
    }
    var bestOffset = -1
    var bestSize = -1
    var bestScore = -1
    for (i in 0 until count) {
        val dirPos = 6 + i * 16
        if (dirPos + 16 > data.size) break
        var w = data[dirPos].toInt() and 0xFF
        if (w == 0) w = 256
        var h = data[dirPos + 1].toInt() and 0xFF
        if (h == 0) h = 256
        val bpp = buf.getShort(dirPos + 6).toInt() and 0xFFFF
        val bytesInRes = buf.getInt(dirPos + 8)
        val imgOffset = buf.getInt(dirPos + 12)
        if (imgOffset < 0 || bytesInRes <= 0 || imgOffset + bytesInRes > data.size) continue
        val score = w * h * Math.max(1, bpp)
        if (score > bestScore) {
            bestScore = score
            bestOffset = imgOffset
            bestSize = bytesInRes
        }
    }
    if (bestOffset < 0 || bestSize <= 0) return null

    // 1. Check if payload is a PNG (89 50 4E 47) or standard image BitmapFactory can decode
    val direct = BitmapFactory.decodeByteArray(data, bestOffset, bestSize)
    if (direct != null) return direct

    // 2. Parse BMP BITMAPINFOHEADER inside ICO
    if (bestSize < 40) return null
    val hdrSize = buf.getInt(bestOffset)
    if (hdrSize < 40 || bestOffset + hdrSize > data.size) return null
    val width = buf.getInt(bestOffset + 4)
    val heightTotal = buf.getInt(bestOffset + 8)
    val height = Math.abs(heightTotal) / 2 // ICO height is doubled (XOR + AND masks)
    if (height <= 0 || width <= 0 || width > 2048 || height > 2048) return null
    val bpp = buf.getShort(bestOffset + 14).toInt() and 0xFFFF
    val compression = buf.getInt(bestOffset + 16)
    val colorsUsed = buf.getInt(bestOffset + 32)
    if (compression != 0) return null

    var paletteEntries = 0
    if (bpp <= 8) {
        paletteEntries = if (colorsUsed > 0) colorsUsed else (1 shl bpp)
    }
    val paletteOffset = bestOffset + hdrSize
    val pixelOffset = paletteOffset + paletteEntries * 4
    if (pixelOffset > bestOffset + bestSize) return null

    var palette: IntArray? = null
    if (paletteEntries > 0) {
        palette = IntArray(paletteEntries)
        var i = 0
        while (i < paletteEntries && paletteOffset + i * 4 + 3 < data.size) {
            val b = data[paletteOffset + i * 4].toInt() and 0xFF
            val g = data[paletteOffset + i * 4 + 1].toInt() and 0xFF
            val r = data[paletteOffset + i * 4 + 2].toInt() and 0xFF
            palette[i] = -0x1000000 or (r shl 16) or (g shl 8) or b
            i++
        }
    }

    val rowStride = ((width * bpp + 31) / 32) * 4
    val xorBytes = rowStride * height
    val andRowStride = ((width + 31) / 32) * 4
    val andOffset = pixelOffset + xorBytes

    val pixels = IntArray(width * height)
    var hasAnyAlpha = false

    for (y in 0 until height) {
        val srcY = if (heightTotal > 0) (height - 1 - y) else y
        val rowPos = pixelOffset + srcY * rowStride
        if (rowPos + rowStride > data.size) break
        for (x in 0 until width) {
            var argb = -0x1000000
            if (bpp == 32) {
                val p = rowPos + x * 4
                val b = data[p].toInt() and 0xFF
                val g = data[p + 1].toInt() and 0xFF
                val r = data[p + 2].toInt() and 0xFF
                val a = data[p + 3].toInt() and 0xFF
                if (a > 0) hasAnyAlpha = true
                argb = (a shl 24) or (r shl 16) or (g shl 8) or b
            } else if (bpp == 24) {
                val p = rowPos + x * 3
                val b = data[p].toInt() and 0xFF
                val g = data[p + 1].toInt() and 0xFF
                val r = data[p + 2].toInt() and 0xFF
                argb = -0x1000000 or (r shl 16) or (g shl 8) or b
            } else if (bpp == 8 && palette != null) {
                val idx = data[rowPos + x].toInt() and 0xFF
                if (idx < palette.size) argb = palette[idx]
            } else if (bpp == 4 && palette != null) {
                val byteVal = data[rowPos + (x shr 1)].toInt() and 0xFF
                val idx = if ((x and 1) == 0) (byteVal shr 4) else (byteVal and 0x0F)
                if (idx < palette.size) argb = palette[idx]
            } else if (bpp == 1 && palette != null) {
                val byteVal = data[rowPos + (x shr 3)].toInt() and 0xFF
                val idx = (byteVal shr (7 - (x and 7))) and 1
                if (idx < palette.size) argb = palette[idx]
            }

            // Apply 1-bit AND transparency mask if not 32-bit with alpha
            if (bpp < 32 && andOffset + (srcY * andRowStride) + (x shr 3) < data.size) {
                val maskByte =
                    data[andOffset + (srcY * andRowStride) + (x shr 3)].toInt() and 0xFF
                val maskBit = (maskByte shr (7 - (x and 7))) and 1
                if (maskBit == 1) {
                    argb = 0x00000000
                }
            }
            pixels[y * width + x] = argb
        }
    }

    if (bpp == 32 && !hasAnyAlpha) {
        for (i in pixels.indices) {
            pixels[i] = pixels[i] or -0x1000000
        }
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

internal fun CustomMedia.onActivityResult(reqCode: Int, resCode: Int, data: Intent?): Boolean {
    if (reqCode != REQ_SYSTEM_FILE_PICKER) return false
    val pick = pendingSystemPick
    pendingSystemPick = null
    if (
        pick == null || resCode != Activity.RESULT_OK || data == null || data.getData() == null
    ) {
        return true
    }
    val uri = data.getData()
    Thread(
            {
                val b = decodeImageOrIcoFromUri(pick.activity, uri, pick.maxW, pick.maxH)
                pick.activity!!.runOnUiThread({
                    if (b != null) {
                        pendingPickedFile = null
                        pendingPickedUri = uri
                        try {
                            pick.callback!!.onImagePicked(b)
                        } finally {
                            pendingPickedFile = null
                            pendingPickedUri = null
                        }
                    } else {
                        android.widget.Toast.makeText(
                                pick.activity,
                                I18n.resourceString(
                                    pick.activity,
                                    R.string.text_could_not_load_selected_image,
                                ),
                                android.widget.Toast.LENGTH_SHORT,
                            )!!
                            .show()
                    }
                })
            },
            "decode-uri",
        )
        .start()
    return true
}

internal fun CustomMedia.matchesImageExtension(name: String, allowIco: Boolean): Boolean {
    val low = name.lowercase(Locale.US)
    if (low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png")) return true
    return allowIco && low.endsWith(".ico")
}

/**
 * Drops cached static bitmap references on memory trim so GC can reclaim them when
 * backgrounded.
 */
internal fun CustomMedia.clearTransientCaches() {
    synchronized(ICON_CACHE) { ICON_CACHE.clear() }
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
    synchronized(redditBmpMap) { redditBmpMap.clear() }
    synchronized(folderCurrentBmpMap) { folderCurrentBmpMap.clear() }
}

// ---------------------------------------------------------------- Custom App Icons

internal fun CustomMedia.safeKey(key: String?, pkg: String?): String {
    val raw =
        if ((pkg != null && !pkg.isEmpty())) pkg else (if (key != null) key else "unknown")
    return raw.replace(("[^a-zA-Z0-9._-]").toRegex(), "_")
}

internal fun CustomMedia.createEditorButton(
    activity: Activity?,
    u: Float,
    text: String?,
    onClick: Runnable?,
): TextView {
    val btn = TextView(activity)
    btn.setText(text)
    btn.setTextColor(-0x140b0b0a)
    btn.setTypeface(Ui.font(activity, "semibold"))
    Ui.textSize(btn, 12f)
    btn.setGravity(Gravity.CENTER)
    btn.setFocusable(true)
    btn.setClickable(true)
    val ph = Math.round(11 * u)
    val pv = Math.round(6 * u)
    btn.setPaddingRelative(ph, pv, ph, pv)

    val bg = GradientDrawable()
    bg.setCornerRadius(10 * u)
    bg.setColor(0x22FFFFFF)
    bg.setStroke(Math.max(1, Math.round(1f * u)), 0x28FFFFFF)
    btn.setBackground(bg)

    btn.setOnFocusChangeListener({ v, has ->
        bg.setColor(if (has) Color.WHITE else 0x22FFFFFF)
        btn.setTextColor(if (has) -0xeeeeec else -0x140b0b0a)
        v!!
            .animate()!!
            .scaleX(if (has) 1.05f else 1f)
            .scaleY(if (has) 1.05f else 1f)
            .setDuration(140)
            .start()
    })
    btn.setOnClickListener({ v -> onClick!!.run() })

    val lp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    lp.setMarginEnd(Math.round(6 * u))
    btn.setLayoutParams(lp)
    return btn
}

internal fun CustomMedia.classicWallTsKey(slot: Int): String {
    val s = Math.max(1, slot)
    return if ((s == 1)) KEY_CLASSIC_WALL_TS else (KEY_CLASSIC_WALL_TS + "_" + s)
}

internal fun CustomMedia.getCustomLockTimestamp(c: Context?): Long {
    if (c == null) return 0L
    return prefs(c)!!.getLong("lock_wall_ts", 0L)
}

@Throws(Exception::class)
internal fun CustomMedia.applySettingsBackupJson(c: Context?, jsonText: String?): Boolean {
    if (jsonText == null || jsonText.trim({ it <= ' ' }).isEmpty()) return false
    val root = org.json.JSONObject(jsonText)
    val prefsObj = root.optJSONObject("prefs")
    if (prefsObj == null) return false

    val prefKeys = prefsObj.keys()
    var restoredFiles = 0
    while (prefKeys.hasNext()) {
        val pName = prefKeys.next()
        val entriesObj = prefsObj.optJSONObject(pName)
        if (entriesObj == null) continue

        val ed = c!!.getSharedPreferences(pName, Context.MODE_PRIVATE)!!.edit()
        ed!!.clear()
        val entryKeys = entriesObj.keys()
        while (entryKeys.hasNext()) {
            val k = entryKeys.next()
            val item = entriesObj.optJSONObject(k)
            if (item == null) continue
            val t = item.optString("t", "")
            if ("bool" == t) {
                ed.putBoolean(k, item.optBoolean("v", false))
            } else if ("int" == t) {
                ed.putInt(k, item.optInt("v", 0))
            } else if ("long" == t) {
                ed.putLong(k, item.optLong("v", 0L))
            } else if ("float" == t) {
                ed.putFloat(k, item.optDouble("v", 0.0).toFloat())
            } else if ("string" == t) {
                ed.putString(k, item.optString("v", ""))
            } else if ("set" == t) {
                val arr = item.optJSONArray("v")
                val set = java.util.LinkedHashSet<String?>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        set.add(arr.optString(i, ""))
                    }
                }
                ed.putStringSet(k, set)
            }
        }
        ed.commit()
        restoredFiles++
    }
    I18n.resetCache()
    if (PowerService.instance != null) {
        PowerService.instance!!.syncVolumeHoldFix()
    }
    return restoredFiles > 0
}

internal fun CustomMedia.showRestoreSettingsPicker(activity: Activity?, onRestored: Runnable?) {
    if (activity == null || activity.isFinishing()) return
    ensureStoragePermissions(activity)
    showRestoreFolderBrowser(activity, null, onRestored)
}
