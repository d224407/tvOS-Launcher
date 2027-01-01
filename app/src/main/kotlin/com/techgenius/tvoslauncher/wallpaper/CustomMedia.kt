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

/**
 * Handles custom app icons (.jpg, .jpeg, .png, .ico), custom wallpapers for Night Scenes & Classic
 * mode, pure-Java .ico decoding, and a remote-friendly TV file selector dialog.
 */
object CustomMedia {
    val REQ_SYSTEM_FILE_PICKER = 9401

    internal val PREF_NAME = "custom_media"
    internal val KEY_SCENE_WALL_TS = "scene_wall_ts"
    internal val KEY_SCENE_FG_TS = "scene_fg_ts"
    internal val KEY_CLASSIC_WALL_TS = "classic_wall_ts"
    internal val KEY_MAX_RES_WALLPAPER = "max_res_wallpaper"

    @Volatile internal var pendingPickedFile: File? = null
    @Volatile internal var pendingPickedUri: Uri? = null

    internal val ICON_CACHE = HashMap<String?, Bitmap?>()
    internal val cachedSceneWalls = HashMap<Int?, Bitmap?>()
    internal val cachedSceneWallTs = HashMap<Int?, Long?>()
    internal val cachedSceneFgs = HashMap<Int?, Bitmap?>()
    internal val cachedSceneFgTs = HashMap<Int?, Long?>()
    internal val cachedClassicWalls = HashMap<Int?, Bitmap?>()
    internal val cachedClassicWallTsMap = HashMap<Int?, Long?>()
    internal var cachedClassicWall: Bitmap? = null
    internal var cachedClassicWallTs = -1L

    val CUSTOM_MODE_SINGLE_MULTI = 0
    val CUSTOM_MODE_FOLDER_SHUFFLE = 1
    val CUSTOM_MODE_REDDIT = 2

    val DEFAULT_REDDIT_SUBS: Array<String?> =
        arrayOf<String?>(
            "wallpapers",
            "EarthPorn",
            "CityPorn",
            "SkyPorn",
            "amoledbackgrounds",
            "MinimalWallpaper",
            "SpacePorn",
            "ArchitecturePorn",
        )
    val REDDIT_INTERVAL_MINS: IntArray = intArrayOf(1, 2, 3, 5, 10, 15, 20, 25, 30, 60, 180)

    internal val redditBmpMap = HashMap<String?, Bitmap?>()
    internal val redditLastFetchMap = HashMap<String?, Long?>()
    internal val redditUrlDeckMap = HashMap<String?, List<String?>?>()
    internal val redditDeckIdxMap = HashMap<String?, Int?>()
    internal val redditLastUrlMap = HashMap<String?, String?>()
    internal val redditFetchingMap = HashMap<String?, Boolean?>()

    internal var pendingSystemPick: PendingSystemPick? = null

    val SCOPE_SCENE = "scene"
    val SCOPE_CLASSIC = "classic"
    val SCOPE_LOCK = "lock"

    internal var cachedLockWall: Bitmap? = null
    internal var cachedLockWallTs = -1L

    internal val folderDeckMap = HashMap<String?, List<File?>?>()
    internal val folderIndexMap = HashMap<String?, Int?>()
    internal val folderPathCacheMap = HashMap<String?, String?>()
    internal val folderCurrentBmpMap = HashMap<String?, Bitmap?>()
    internal val folderCurrentFileMap = HashMap<String?, String?>()

    internal val redditCallbacksMap = java.util.HashMap<String?, MutableList<Runnable?>?>()

    // ---------------------------------------------------------------- Settings Backup & Restore
    // (Download/tvos-launcher-settings.json)

    val SETTINGS_BACKUP_FILENAME = "tvos-launcher-settings.json"

    internal val KNOWN_PREF_NAMES =
        arrayOf<String?>(
            "settings",
            "setup",
            "profiles",
            "home",
            "home_default",
            "app_custom_names",
            "button_mapper",
            "control_panel",
            "weather",
            "suggestions",
            "inputs",
            "clicks",
            "media_watch",
            "cleanyourtv",
            "cleanyourtv_prefs",
            "local_adb",
            "present",
            "custom_media",
            "app_updater",
            "screensaver",
        )

    fun interface ImagePickedCallback {
        fun onImagePicked(bitmap: Bitmap?)
    }

    fun interface FolderPickedCallback {
        fun onFolderPicked(folder: File?, imageCount: Int)
    }

    internal class PendingSystemPick(
        val activity: Activity?,
        val allowIco: Boolean,
        val maxW: Int,
        val maxH: Int,
        val callback: ImagePickedCallback?,
    )

    @JvmOverloads
    fun hasCustomSceneWallpaper(c: Context?, slot: Int = 1): Boolean {
        if (c == null) return false
        val f = sceneWallFile(c, slot)
        return f.exists() && f.length() > 0
    }

    @JvmOverloads
    fun getCustomSceneTimestamp(c: Context?, slot: Int = 1): Long {
        return prefs(c!!)!!.getLong(sceneWallTsKey(slot), 0L)
    }

    @JvmOverloads
    fun hasCustomClassicWallpaper(
        c: Context?,
        slot: Int = getActiveCustomSlot(c, SCOPE_CLASSIC),
    ): Boolean {
        if (c == null) return false
        val f = classicWallFile(c, slot)
        return f.exists() && f.length() > 0
    }

    @JvmOverloads
    fun getCustomClassicWallpaper(
        c: Context?,
        slot: Int = getActiveCustomSlot(c, SCOPE_CLASSIC),
    ): Bitmap? {
        if (c == null) return null
        val s = Math.max(1, slot)
        val ts = prefs(c)!!.getLong(classicWallTsKey(s), 0L)
        synchronized(cachedClassicWalls) {
            val cached = cachedClassicWalls.get(s)
            val cTs = cachedClassicWallTsMap.get(s)
            if (cached != null && !cached.isRecycled() && cTs != null && cTs == ts) {
                return cached
            }
        }
        val maxRes = isMaxResolutionWallpaperEnabled(c)
        var f: File? = classicWallFile(c, s)
        var orig: File? = classicWallOrigFile(c, s)
        if (!f!!.exists() || f.length() == 0L) {
            if (s != 1) {
                f = classicWallFile(c, 1)
                orig = classicWallOrigFile(c, 1)
            }
            if (!f.exists() || f.length() == 0L) return null
        }
        val source = if ((maxRes && orig!!.exists() && orig.length() > 0)) orig else f
        try {
            val bounds = getPreferredWallpaperBounds(c)
            val b =
                if (maxRes) decodeBitmapFromFile(source, bounds[0], bounds[1])
                else decodeBitmapFromFile(source, 1280, 720)
            if (b != null) {
                synchronized(cachedClassicWalls) {
                    cachedClassicWalls.put(s, b)
                    cachedClassicWallTsMap.put(s, ts)
                }
            }
            return b
        } catch (t: Throwable) {
            return null
        }
    }

    fun interface SimpleFolderPickedCallback {
        fun onFolderSelected(folder: File?)
    }

}
