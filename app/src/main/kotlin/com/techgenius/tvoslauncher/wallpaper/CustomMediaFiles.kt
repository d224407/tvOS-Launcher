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
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.execShellOutput
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.adb.isPaired
import com.techgenius.tvoslauncher.adb.readAll
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.wallpaper.CustomMedia.FolderPickedCallback
import com.techgenius.tvoslauncher.wallpaper.CustomMedia.ImagePickedCallback
import com.techgenius.tvoslauncher.wallpaper.CustomMedia.SimpleFolderPickedCallback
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

internal fun CustomMedia.sceneWallFile(c: Context, slot: Int): File {
    val s = Math.max(1, slot)
    val name =
        if ((s == 1)) "custom_scene_wallpaper.jpg" else ("custom_scene_wallpaper_" + s + ".jpg")
    return File(c.getFilesDir(), name)
}

internal fun CustomMedia.sceneWallOrigFile(c: Context, slot: Int): File {
    val s = Math.max(1, slot)
    val name =
        if ((s == 1)) "custom_scene_wallpaper_orig.img"
        else ("custom_scene_wallpaper_orig_" + s + ".img")
    return File(c.getFilesDir(), name)
}

internal fun CustomMedia.sceneFgFile(c: Context, slot: Int): File {
    val s = Math.max(1, slot)
    val name = if ((s == 1)) "custom_scene_fg.png" else ("custom_scene_fg_" + s + ".png")
    return File(c.getFilesDir(), name)
}

internal fun CustomMedia.classicWallFile(c: Context, slot: Int = 1): File {
    val s = Math.max(1, slot)
    val name =
        if ((s == 1)) "custom_classic_wallpaper.jpg"
        else ("custom_classic_wallpaper_" + s + ".jpg")
    return File(c.getFilesDir(), name)
}

internal fun CustomMedia.classicWallOrigFile(c: Context, slot: Int): File {
    val s = Math.max(1, slot)
    val name =
        if ((s == 1)) "custom_classic_wallpaper_orig.img"
        else ("custom_classic_wallpaper_orig_" + s + ".img")
    return File(c.getFilesDir(), name)
}

// ---------------------------------------------------------------- Lock Screen Custom Wallpaper
// & Folder Shuffle

internal fun CustomMedia.lockWallFile(c: Context): File {
    val dir = File(c.getFilesDir(), "custom_wallpapers")
    if (!dir.exists()) dir.mkdirs()
    return File(dir, "lock_wallpaper.jpg")
}

internal fun CustomMedia.lockWallOrigFile(c: Context): File {
    val dir = File(c.getFilesDir(), "custom_wallpapers")
    if (!dir.exists()) dir.mkdirs()
    return File(dir, "lock_wallpaper_orig.img")
}

internal fun CustomMedia.setWallpaperShuffleFolder(c: Context?, scope: String?, folderPath: String?) {
    if (c == null || scope == null) return
    val clean = if (folderPath == null) "" else folderPath.trim({ it <= ' ' })
    prefs(c)!!
        .edit()!!
        .putString("shuffle_folder_" + scope, clean)!!
        .putLong("shuffle_folder_ts_" + scope, System.currentTimeMillis())!!
        .apply()
    synchronized(folderDeckMap) {
        folderDeckMap.remove(scope)
        folderIndexMap.remove(scope)
        folderPathCacheMap.remove(scope)
        folderCurrentBmpMap.remove(scope)
        folderCurrentFileMap.remove(scope)
    }
}

internal fun CustomMedia.getWallpaperShuffleFolder(c: Context?, scope: String?): String {
    if (c == null || scope == null) return ""
    val p = prefs(c)!!.getString("shuffle_folder_" + scope, "")
    return if (p != null) p else ""
}

internal fun CustomMedia.hasWallpaperShuffleFolder(c: Context?, scope: String?): Boolean {
    val path = getWallpaperShuffleFolder(c, scope)
    if (path.isEmpty()) return false
    val dir = File(path)
    return dir.exists() && dir.isDirectory() && countImagesInFolder(dir) > 0
}

internal fun CustomMedia.countImagesInFolder(dir: File?): Int {
    return listFolderImages(dir).size
}

internal fun CustomMedia.isFolderImageDisabled(c: Context?, scope: String?, absPath: String?): Boolean {
    if (c == null || scope == null || absPath == null) return false
    val set = prefs(c)!!.getStringSet("disabled_folder_imgs_" + scope, null)
    return set != null && set.contains(absPath)
}

internal fun CustomMedia.setFolderImageDisabled(c: Context?, scope: String?, absPath: String?, disabled: Boolean) {
    if (c == null || scope == null || absPath == null) return
    val sp = prefs(c)
    val key = "disabled_folder_imgs_" + scope
    val cur = sp!!.getStringSet(key, null)
    val next =
        if (cur != null) java.util.HashSet<String?>(cur) else java.util.HashSet<String?>()
    if (disabled) next.add(absPath) else next.remove(absPath)
    sp.edit()!!
        .putStringSet(key, next)!!
        .putLong("shuffle_folder_ts_" + scope, System.currentTimeMillis())!!
        .apply()
    synchronized(folderDeckMap) {
        folderDeckMap.remove(scope)
        folderIndexMap.remove(scope)
        folderCurrentBmpMap.remove(scope)
    }
}

internal fun CustomMedia.listEnabledFolderImages(c: Context?, scope: String?, dir: File?): List<File?> {
    val all = listFolderImages(dir)
    if (c == null || scope == null || all.isEmpty()) return all
    val disabled = prefs(c)!!.getStringSet("disabled_folder_imgs_" + scope, null)
    if (disabled == null || disabled.isEmpty()) return all
    val enabled = ArrayList<File?>()
    for (f in all) {
        if (!disabled.contains(f!!.getAbsolutePath())) {
            enabled.add(f)
        }
    }
    return if (enabled.isEmpty()) all else enabled
}

internal fun CustomMedia.listFolderImages(dir: File?): List<File?> {
    val out = ArrayList<File?>()
    if (dir == null || !dir.exists() || !dir.isDirectory()) return out
    val children = dir.listFiles()
    if (children == null) return out
    for (f in children) {
        if (f == null || f.getName().startsWith(".")) continue
        if (f.isFile() && matchesImageExtension(f.getName(), false)) {
            out.add(f)
        } else if (f.isDirectory()) {
            // Also include images 1 level deep inside the selected folder
            val sub = f.listFiles()
            if (sub != null) {
                for (sf in sub) {
                    if (
                        (sf != null &&
                            !sf.getName().startsWith(".") &&
                            sf.isFile() &&
                            matchesImageExtension(sf.getName(), false))
                    ) {
                        out.add(sf)
                    }
                }
            }
        }
        if (out.size >= 500) break
    }
    return out
}

internal fun CustomMedia.getWallpaperShuffleFolderSummary(c: Context?, scope: String?): String? {
    val path = getWallpaperShuffleFolder(c, scope)
    if (path.isEmpty()) {
        return I18n.resourceString(c, R.string.text_not_selected)
    }
    val dir = File(path)
    val all = listFolderImages(dir)
    val count = all.size
    if (count <= 0) {
        return dir.getName()
    }
    val enabled = listEnabledFolderImages(c, scope, dir)
    if (enabled.size < count) {
        return dir.getName() +
            " (" +
            enabled.size +
            "/" +
            count +
            " " +
            I18n.resourceString(c, R.string.text_images) +
            ")"
    }
    return dir.getName() +
        " (" +
        count +
        " " +
        I18n.resourceString(c, R.string.text_images) +
        ")"
}

internal fun CustomMedia.getNextShuffledFolderBitmap(
    c: Context?,
    scope: String?,
    reqW: Int,
    reqH: Int,
    advance: Boolean,
): Bitmap? {
    if (c == null || scope == null) return null
    val path = getWallpaperShuffleFolder(c, scope)
    if (path.isEmpty()) return null
    var targetFile: File? = null
    synchronized(folderDeckMap) {
        if (!advance) {
            val cur = folderCurrentBmpMap.get(scope)
            if (cur != null && !cur.isRecycled()) {
                return cur
            }
        }
        var deck = folderDeckMap.get(scope)
        val cachedPath = folderPathCacheMap.get(scope)
        if (deck == null || deck.isEmpty() || path != cachedPath) {
            deck = listEnabledFolderImages(c, scope, File(path))
            if (deck.isEmpty()) return null
            Collections.shuffle(deck)
            folderDeckMap.put(scope, deck)
            folderPathCacheMap.put(scope, path)
            folderIndexMap.put(scope, 0)
        }
        var idx = folderIndexMap[scope] ?: 0
        if (advance) {
            idx++
            if (idx >= deck.size) {
                val lastFile = folderCurrentFileMap.get(scope)
                Collections.shuffle(deck)
                if (
                    deck.size > 1 &&
                        lastFile != null &&
                        deck.get(0)!!.getAbsolutePath() == lastFile
                ) {
                    Collections.swap(deck, 0, deck.size - 1)
                }
                idx = 0
            }
            folderIndexMap.put(scope, idx)
        }
        if (idx >= 0 && idx < deck.size) {
            targetFile = deck.get(idx)
        }
    }
    if (targetFile == null || !targetFile!!.exists()) return null
    val maxRes = isMaxResolutionWallpaperEnabled(c)
    val bounds = getPreferredWallpaperBounds(c)
    val decW = if (maxRes) Math.max(bounds[0], reqW) else Math.max(1280, reqW)
    val decH = if (maxRes) Math.max(bounds[1], reqH) else Math.max(720, reqH)
    val raw = decodeBitmapFromFile(targetFile, decW, decH)
    if (raw == null) return null
    val result: Bitmap?
    if (maxRes) {
        result = raw
    } else {
        result = scaleCenterCropOrFit(raw, decW, decH, true)
        if (result != raw) raw.recycle()
    }
    synchronized(folderDeckMap) {
        folderCurrentBmpMap.put(scope, result)
        folderCurrentFileMap.put(scope, targetFile!!.getAbsolutePath())
    }
    return result
}

internal fun CustomMedia.decodeBitmapFromFile(f: File?, maxW: Int, maxH: Int): Bitmap? {
    try {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeFile(f!!.getAbsolutePath(), bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (
            bounds.outWidth / (sample * 2) >= maxW && bounds.outHeight / (sample * 2) >= maxH
        ) {
            sample *= 2
        }
        while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) {
            sample *= 2
        }
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
        return BitmapFactory.decodeFile(f.getAbsolutePath(), opts)
    } catch (t: Throwable) {
        return null
    }
}

@Throws(Exception::class)
internal fun CustomMedia.readFileBytes(f: File, maxBytes: Int): ByteArray? {
    val len = f.length()
    if (len <= 0 || len > maxBytes) return null
    val data = ByteArray(len.toInt())
    FileInputStream(f)
        .use({ fis ->
            var off = 0
            while (off < data.size) {
                val r = fis.read(data, off, data.size - off)
                if (r <= 0) break
                off += r
            }
        })
    return data
}

// ---------------------------------------------------------------- File Selector Dialog

internal fun CustomMedia.ensureStoragePermissions(a: Activity?) {
    if (a == null) return
    // Also grant silently via LocalAdb if paired and in Persistent ADB Mode or ADB WiFi Mode
    if (
        (LocalAdb.isPaired(a) &&
            ((LocalAdb.getAdbMode(a) == LocalAdb.ADB_MODE_PERSISTENT ||
                LocalAdb.getAdbMode(a) == LocalAdb.ADB_MODE_WIFI)))
    ) {
        Thread({
                try {
                    val pkg = a.getPackageName()
                    LocalAdb.execShellOutput(
                        a,
                        ("pm grant " +
                            pkg +
                            " android.permission.READ_EXTERNAL_STORAGE 2>/dev/null; " +
                            "pm grant " +
                            pkg +
                            " android.permission.WRITE_EXTERNAL_STORAGE 2>/dev/null; " +
                            "pm grant " +
                            pkg +
                            " android.permission.READ_MEDIA_IMAGES 2>/dev/null; " +
                            "appops set " +
                            pkg +
                            " MANAGE_EXTERNAL_STORAGE allow 2>/dev/null; " +
                            "appops set " +
                            pkg +
                            " READ_EXTERNAL_STORAGE allow 2>/dev/null; " +
                            "appops set " +
                            pkg +
                            " READ_MEDIA_IMAGES allow 2>/dev/null"),
                    )
                } catch (ignored: Throwable) {}
            })
            .start()
    }
    try {
        if (Build.VERSION.SDK_INT >= 33) {
            if (
                a.checkSelfPermission("android.permission.READ_MEDIA_IMAGES") !=
                    PackageManager.PERMISSION_GRANTED
            ) {
                a.requestPermissions(
                    arrayOf<String?>(
                        "android.permission.READ_MEDIA_IMAGES",
                        "android.permission.READ_EXTERNAL_STORAGE",
                    ),
                    9402,
                )
            }
        } else {
            if (
                (a.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) !=
                    PackageManager.PERMISSION_GRANTED ||
                    a.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                        PackageManager.PERMISSION_GRANTED)
            ) {
                a.requestPermissions(
                    arrayOf<String?>(
                        android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    ),
                    9402,
                )
            }
        }
    } catch (ignored: Throwable) {}
}

internal fun CustomMedia.showImageFilePicker(
    activity: Activity?,
    title: String?,
    allowIco: Boolean,
    maxW: Int,
    maxH: Int,
    resetLabel: String?,
    onReset: Runnable?,
    callback: ImagePickedCallback?,
) {
    if (activity == null || activity.isFinishing()) return
    ensureStoragePermissions(activity)
    showDirectoryBrowser(
        activity,
        title,
        null,
        allowIco,
        maxW,
        maxH,
        resetLabel,
        onReset,
        callback,
    )
}

internal fun CustomMedia.getStorageRoots(c: Context?): Map<String?, File?> {
    val roots = LinkedHashMap<String?, File?>()
    var ext = Environment.getExternalStorageDirectory()
    if (ext == null || !ext.exists()) {
        ext = File("/storage/emulated/0")
    }
    if (!ext.exists()) {
        ext = File("/sdcard")
    }
    if (ext.exists()) {
        val dl = File(ext, "Download")
        if (dl.exists() && dl.isDirectory())
            roots.put(
                "\ud83d\udce5  " +
                    I18n.resourceString(c, R.string.text_download) +
                    " (" +
                    dl.getAbsolutePath() +
                    ")",
                dl,
            )
        val pics = File(ext, "Pictures")
        if (pics.exists() && pics.isDirectory())
            roots.put(
                "\ud83d\uddbc\ufe0f  " +
                    I18n.resourceString(c, R.string.text_pictures) +
                    " (" +
                    pics.getAbsolutePath() +
                    ")",
                pics,
            )
        val dcim = File(ext, "DCIM")
        if (dcim.exists() && dcim.isDirectory())
            roots.put("📷  DCIM (" + dcim.getAbsolutePath() + ")", dcim)
        roots.put(
            "\ud83d\udcbe  " +
                I18n.resourceString(c, R.string.text_internal_storage) +
                " (" +
                ext.getAbsolutePath() +
                ")",
            ext,
        )
    }
    // Check USB drives in /storage and /mnt/media_rw
    val mountParents =
        arrayOf<String?>("/storage", "/mnt/media_rw", "/mnt/usb", "/mnt/usb_storage")
    for (mp in mountParents) {
        val parent = File(mp!!)
        val children = parent.listFiles()
        if (children == null) continue
        for (ch in children) {
            val n = ch!!.getName()
            if ("emulated" == n || "self" == n || "enc_emulated" == n) continue
            if (ch.isDirectory() && ch.canRead()) {
                roots.put(
                    "\ud83d\udd0c  " +
                        I18n.resourceString(c, R.string.text_usb_storage) +
                        " (" +
                        ch.getAbsolutePath() +
                        ")",
                    ch,
                )
            }
        }
    }
    return roots
}

internal fun CustomMedia.showFolderPicker(
    activity: Activity?,
    scope: String?,
    title: String?,
    callback: SimpleFolderPickedCallback?,
) {
    showFolderPicker(
        activity,
        title,
        { folder, count ->
            if (folder != null) {
                setWallpaperShuffleFolder(activity, scope, folder.getAbsolutePath())
                if (callback != null) callback.onFolderSelected(folder)
            }
        },
    )
}

internal fun CustomMedia.showFolderPicker(activity: Activity?, title: String?, callback: FolderPickedCallback?) {
    if (activity == null || activity.isFinishing()) return
    ensureStoragePermissions(activity)
    showFolderBrowser(activity, title, null, callback)
}

internal fun CustomMedia.showFolderBrowser(
    activity: Activity?,
    title: String?,
    currentDir: File?,
    callback: FolderPickedCallback?,
) {
    if (activity == null || activity.isFinishing()) return

    val labels = ArrayList<String?>()
    val actions = ArrayList<Runnable?>()

    if (currentDir == null) {
        val roots = getStorageRoots(activity)
        for (entry in roots.entries) {
            val dir = entry.value
            labels.add(entry.key)
            actions.add({ showFolderBrowser(activity, title, dir, callback) })
        }
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            labels.add(
                "🔓  " + I18n.resourceString(activity, R.string.text_grant_all_files_access)
            )
            actions.add({
                try {
                    val i =
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + activity.getPackageName()!!),
                        )
                    activity.startActivity(i)
                } catch (t: Throwable) {
                    try {
                        activity.startActivity(
                            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        )
                    } catch (ignored: Throwable) {}
                }
            })
        }
    } else {
        val imgCount = countImagesInFolder(currentDir)
        if (imgCount > 0) {
            labels.add(
                "✓  " +
                    I18n.resourceString(
                        activity,
                        R.string.folder_select_shuffle_count,
                        imgCount,
                    )
            )
            actions.add({ if (callback != null) callback.onFolderPicked(currentDir, imgCount) })
        } else {
            labels.add(
                "ℹ️  " +
                    I18n.resourceString(
                        activity,
                        R.string.text_no_images_in_this_folder_open_a_subfolde,
                    )
            )
            actions.add({ showFolderBrowser(activity, title, currentDir, callback) })
        }

        labels.add(
            "⬆️  .. (" +
                I18n.resourceString(activity, R.string.text_back_to_parent_folder) +
                ")"
        )
        actions.add({
            val parent = currentDir.getParentFile()
            if (
                (parent != null &&
                    parent.canRead() &&
                    currentDir.getAbsolutePath() != "/storage/emulated/0" &&
                    currentDir.getAbsolutePath() != "/sdcard")
            ) {
                showFolderBrowser(activity, title, parent, callback)
            } else {
                showFolderBrowser(activity, title, null, callback)
            }
        })

        val files = currentDir.listFiles()
        if (files != null && files.size > 0) {
            val dirs = ArrayList<File?>()
            for (f in files) {
                if (f != null && !f.getName().startsWith(".") && f.isDirectory()) {
                    dirs.add(f)
                }
            }
            Collections.sort<File?>(
                dirs,
                { a, b -> a!!.getName().compareTo(b!!.getName(), ignoreCase = true) },
            )
            for (d in dirs) {
                val subCount = countImagesInFolder(d)
                val badge =
                    if (subCount > 0)
                        "  (" +
                            subCount +
                            " " +
                            I18n.resourceString(activity, R.string.text_images) +
                            ")"
                    else ""
                labels.add("📁  " + d!!.getName() + badge)
                actions.add({ showFolderBrowser(activity, title, d, callback) })
            }
        }
    }

    val dlgTitle = if (currentDir == null) title else currentDir.getAbsolutePath()

    GlassChoices(activity, dlgTitle!!)
        .setItems(
            labels.toTypedArray<String?>(),
            { d, which ->
                if (which >= 0 && which < actions.size) {
                    actions.get(which)!!.run()
                }
            },
        )
        .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)
        .show()
}

internal fun CustomMedia.resolveDownloadFolder(): File {
    var dl: File? = null
    try {
        dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    } catch (ignored: Throwable) {}

    if (dl == null) {
        var ext = Environment.getExternalStorageDirectory()
        if (ext == null || !ext.exists()) {
            ext = File("/storage/emulated/0")
        }
        if (!ext.exists()) {
            ext = File("/sdcard")
        }
        dl = File(ext, "Download")
    }
    if (!dl.exists()) {

        dl.mkdirs()
    }
    return dl
}

internal fun CustomMedia.showRestoreFolderBrowser(
    activity: Activity?,
    currentDir: File?,
    onRestored: Runnable?,
) {
    if (activity == null || activity.isFinishing()) return

    val labels = ArrayList<String?>()
    val actions = ArrayList<Runnable?>()

    if (currentDir == null) {
        val dl = resolveDownloadFolder()
        val defaultBackup = File(dl, SETTINGS_BACKUP_FILENAME)
        if (defaultBackup.exists() && defaultBackup.isFile()) {
            labels.add(
                "⚡  " +
                    I18n.resourceString(
                        activity,
                        R.string.settings_restore_from_download,
                        SETTINGS_BACKUP_FILENAME,
                    )
            )
            actions.add({ restoreSettingsFromFile(activity, defaultBackup, onRestored) })
        }
        val roots = getStorageRoots(activity)
        for (entry in roots.entries) {
            val dir = entry.value
            labels.add(entry.key)
            actions.add({ showRestoreFolderBrowser(activity, dir, onRestored) })
        }
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            labels.add(
                "🔓  " + I18n.resourceString(activity, R.string.text_grant_all_files_access)
            )
            actions.add({
                try {
                    val i =
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + activity.getPackageName()!!),
                        )
                    activity.startActivity(i)
                } catch (t: Throwable) {
                    try {
                        activity.startActivity(
                            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        )
                    } catch (ignored: Throwable) {}
                }
            })
        }
    } else {
        val defaultInFolder = File(currentDir, SETTINGS_BACKUP_FILENAME)
        if (defaultInFolder.exists() && defaultInFolder.isFile()) {
            labels.add(
                "✓  " +
                    I18n.resourceString(
                        activity,
                        R.string.settings_restore_from_folder,
                        SETTINGS_BACKUP_FILENAME,
                    )
            )
            actions.add({ restoreSettingsFromFile(activity, defaultInFolder, onRestored) })
        }

        labels.add(
            "⬆️  .. (" +
                I18n.resourceString(activity, R.string.text_back_to_parent_folder) +
                ")"
        )
        actions.add({
            val parent = currentDir.getParentFile()
            if (
                (parent != null &&
                    parent.canRead() &&
                    currentDir.getAbsolutePath() != "/storage/emulated/0" &&
                    currentDir.getAbsolutePath() != "/sdcard")
            ) {
                showRestoreFolderBrowser(activity, parent, onRestored)
            } else {
                showRestoreFolderBrowser(activity, null, onRestored)
            }
        })

        val files = currentDir.listFiles()
        if (files != null && files.size > 0) {
            val dirs = ArrayList<File?>()
            val jsons = ArrayList<File?>()
            for (f in files) {
                if (f == null || f.getName().startsWith(".")) continue
                if (f.isDirectory()) {
                    dirs.add(f)
                } else if (f.isFile() && f.getName().lowercase(Locale.US).endsWith(".json")) {
                    jsons.add(f)
                }
            }
            Collections.sort<File?>(
                dirs,
                { a, b -> a!!.getName().compareTo(b!!.getName(), ignoreCase = true) },
            )
            Collections.sort<File?>(
                jsons,
                { a, b -> a!!.getName().compareTo(b!!.getName(), ignoreCase = true) },
            )

            for (jf in jsons) {
                val kb = Math.max(1L, jf!!.length() / 1024L)
                labels.add("📄  " + jf.getName() + "  (" + kb + " KB)")
                actions.add({ restoreSettingsFromFile(activity, jf, onRestored) })
            }
            for (d in dirs) {
                val subBackup = File(d, SETTINGS_BACKUP_FILENAME)
                val badge =
                    if ((subBackup.exists() && subBackup.isFile()))
                        "  (" + SETTINGS_BACKUP_FILENAME + ")"
                    else ""
                labels.add("📁  " + d!!.getName() + badge)
                actions.add({ showRestoreFolderBrowser(activity, d, onRestored) })
            }
        }
        if (labels.size == 1) {
            labels.add(
                "ℹ️  " +
                    I18n.resourceString(
                        activity,
                        R.string.text_no_settings_backup_json_found_in_this_fo,
                    )
            )
            actions.add({ showRestoreFolderBrowser(activity, currentDir, onRestored) })
        }
    }

    val dlgTitle =
        if (currentDir == null)
            I18n.resourceString(activity, R.string.text_choose_folder_to_restore_settings)
        else currentDir.getAbsolutePath()

    GlassChoices(activity, dlgTitle!!)
        .setItems(
            labels.toTypedArray<String?>(),
            { d, which ->
                if (which >= 0 && which < actions.size) {
                    actions.get(which)!!.run()
                }
            },
        )
        .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)
        .show()
}

internal fun CustomMedia.restoreSettingsFromFile(activity: Activity?, file: File?, onRestored: Runnable?) {
    if (activity == null || file == null) return
    Thread(
            {
                var ok = false
                var errMsg: String? = null
                try {
                    val bytes: ByteArray?
                    java.io
                        .FileInputStream(file)
                        .use({ fis -> bytes = Suggestions.readAll(fis) })
                    val json = String(bytes!!, java.nio.charset.StandardCharsets.UTF_8!!)
                    ok = applySettingsBackupJson(activity, json)
                } catch (e: Throwable) {
                    errMsg = e.message
                }

                val success = ok
                val finalErr = errMsg
                activity.runOnUiThread({
                    if (activity.isFinishing()) return@runOnUiThread
                    if (success) {
                        if (onRestored != null) onRestored.run()
                        AlertDialog.Builder(
                                activity,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                            )
                            .setTitle(
                                I18n.resourceString(activity, R.string.text_settings_restored)
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    activity,
                                    R.string.settings_restored_from_path,
                                    file.getAbsolutePath(),
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(activity, R.string.text_ok),
                                { d, w -> activity.recreate() },
                            )!!
                            .setOnCancelListener({ d -> activity.recreate() })!!
                            .show()
                    } else {
                        AlertDialog.Builder(
                                activity,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                            )
                            .setTitle(
                                I18n.resourceString(activity, R.string.text_restore_failed)
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    activity,
                                    R.string.settings_restore_failed_from_path,
                                    file.getAbsolutePath() +
                                        (if (finalErr != null) "\n\n" + finalErr else ""),
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(activity, R.string.text_ok),
                                null,
                            )!!
                            .show()
                    }
                })
            },
            "settings-restore",
        )
        .start()
}
