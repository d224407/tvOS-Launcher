package com.techgenius.tvoslauncher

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
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.HashMap
import java.util.Locale

/**
 * Couch-TV multi-layer background scenes with giant refractive glass clock, foreground depth
 * cutouts (mountains, volcano, fog hills, rainforest canopy), waterline reflection, date/weather
 * header, and Look & Scenes settings state.
 */
object Scenes {

    val LOOK_SCENES = "scenes"
    val LOOK_CLASSIC = "classic"
    val CUSTOM_ID = "custom"
    val MAX_CUSTOM_SCENES = 5
    val CUSTOM_IDS: Array<String?> =
        arrayOf<String?>("custom", "custom_2", "custom_3", "custom_4", "custom_5")
    val FOLDER_SHUFFLE_ID = "folder_shuffle"
    val REDDIT_WALLPAPER_ID = "reddit_wall"
    val LOCK_CUSTOM_ID = "lock_custom"
    val LOCK_FOLDER_SHUFFLE_ID = "lock_folder_shuffle"

    val CLOCK_POS_DYNAMIC = "dynamic"
    val CLOCK_POS_LEFT = "left"
    val CLOCK_POS_CENTER = "center"
    val CLOCK_POS_RIGHT = "right"
    val CLOCK_POSITIONS: Array<String?> =
        arrayOf<String?>(CLOCK_POS_LEFT, CLOCK_POS_CENTER, CLOCK_POS_RIGHT)
    val DEFAULT_CLOCK_POSITIONS: Array<String?> =
        arrayOf<String?>(CLOCK_POS_DYNAMIC, CLOCK_POS_LEFT, CLOCK_POS_CENTER, CLOCK_POS_RIGHT)

    val CLOCK_STYLE_DUO = "duo"
    val CLOCK_STYLE_ROUNDED = "rounded"
    val CLOCK_STYLE_TALL = "tall"
    val CLOCK_STYLES: Array<String?> =
        arrayOf<String?>(CLOCK_STYLE_DUO, CLOCK_STYLE_ROUNDED, CLOCK_STYLE_TALL)

    val STAY_OPTIONS: IntArray =
        intArrayOf(10, 15, 20, 30, 45, 60, 120, 180, 300, 600, 900, 1200, 1500, 1800, 3600)
    val LOCK_IDLE_OPTIONS: IntArray = intArrayOf(0, 1, 2, 3, 5, 10, 15, 20, 25, 30, 60)

    val ALL: Array<Spec?> =
        arrayOf<Spec?>(
            Spec(
                "night",
                R.string.scene_night,
                "backgrounds/scene-night.jpg",
                "backgrounds/scene-night-glass.jpg",
                "backgrounds/scene-night-fg.webp",
                false,
                false,
                false,
                62f,
                178f,
                0f,
                42f,
                0f,
                false,
            ),
            Spec(
                "golden",
                R.string.scene_golden_hour,
                "backgrounds/scene-golden.jpg",
                "backgrounds/scene-golden-glass.jpg",
                "backgrounds/scene-golden-fg.webp",
                false,
                false,
                false,
                76f,
                195f,
                0f,
                53f,
                0f,
                false,
            ),
            Spec(
                "water",
                R.string.scene_waterline,
                "backgrounds/scene-water.jpg",
                "backgrounds/scene-water-glass.jpg",
                null,
                true,
                false,
                false,
                134f,
                210f,
                0f,
                108f,
                0f,
                false,
            ),
            Spec(
                "fog",
                R.string.scene_fog,
                "backgrounds/scene-fog.jpg",
                "backgrounds/scene-fog-glass.jpg",
                "backgrounds/scene-fog-fg.webp",
                false,
                true,
                true,
                86f,
                235f,
                48f,
                58f,
                52f,
                true,
            ),
            Spec(
                "dawn",
                R.string.scene_rainforest_dawn,
                "backgrounds/scene-dawn.jpg",
                "backgrounds/scene-dawn-glass.jpg",
                "backgrounds/scene-dawn-fg.webp",
                false,
                false,
                false,
                115f,
                200f,
                0f,
                88f,
                0f,
                false,
            ),
        )

    val CUSTOM_SPEC =
        Spec(
            CUSTOM_ID,
            R.string.text_custom,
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

    val CUSTOM_SPECS: Array<Spec?> =
        arrayOf<Spec?>(
            CUSTOM_SPEC,
            Spec(
                "custom_2",
                R.string.scene_custom_number,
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
            ),
            Spec(
                "custom_3",
                R.string.scene_custom_number,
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
            ),
            Spec(
                "custom_4",
                R.string.scene_custom_number,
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
            ),
            Spec(
                "custom_5",
                R.string.scene_custom_number,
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
            ),
        )

    val FOLDER_SHUFFLE_SPEC =
        Spec(
            FOLDER_SHUFFLE_ID,
            R.string.scene_folder_shuffle,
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

    val REDDIT_WALLPAPER_SPEC =
        Spec(
            REDDIT_WALLPAPER_ID,
            R.string.text_reddit_wallpapers,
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

    val LOCK_CUSTOM_SPEC =
        Spec(
            LOCK_CUSTOM_ID,
            R.string.scene_custom_lock_image,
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

    val LOCK_FOLDER_SHUFFLE_SPEC =
        Spec(
            LOCK_FOLDER_SHUFFLE_ID,
            R.string.scene_folder_shuffle,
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

    val CLASSIC_GRADIENTS: Array<ClassicWallpaper?> =
        arrayOf<ClassicWallpaper?>(
            ClassicWallpaper("grad:aurora", R.string.scene_gradient_aurora),
            ClassicWallpaper("grad:midnight", R.string.wallpaper_midnight),
            ClassicWallpaper("grad:ocean", R.string.wallpaper_ocean),
            ClassicWallpaper("grad:sunset", R.string.wallpaper_sunset),
            ClassicWallpaper("grad:graphite", R.string.wallpaper_graphite),
        )

    val CLASSIC_PHOTOS: Array<ClassicWallpaper?> =
        arrayOf<ClassicWallpaper?>(
            ClassicWallpaper("tessellated-pavement.jpg", R.string.scene_photo_tessellated),
            ClassicWallpaper("grose-valley.jpg", R.string.wallpaper_grose_valley),
            ClassicWallpaper("albury-storm.jpg", R.string.wallpaper_albury_storm),
            ClassicWallpaper("aresquiers-beach.jpg", R.string.wallpaper_aresquiers_beach),
            ClassicWallpaper("vang-vieng-sunset.jpg", R.string.wallpaper_vang_vieng_sunset),
        )

    private val PREFIX_APP_DOCK_ROW = "dock_app_row_"

    // ─── Clock Color Presets ───────────────────────────────────────────────

    val CLOCK_COLOR_GLASS = "glass"
    val CLOCK_COLOR_WHITE = "white"
    val CLOCK_COLOR_GOLD = "gold"
    val CLOCK_COLOR_BLUE = "blue"
    val CLOCK_COLOR_MINT = "mint"
    val CLOCK_COLOR_ROSE = "rose"
    val CLOCK_COLOR_VIOLET = "violet"

    private val CLOCK_COLORS =
        arrayOf<String?>(
            CLOCK_COLOR_GLASS,
            CLOCK_COLOR_WHITE,
            CLOCK_COLOR_GOLD,
            CLOCK_COLOR_BLUE,
            CLOCK_COLOR_MINT,
            CLOCK_COLOR_ROSE,
            CLOCK_COLOR_VIOLET,
        )

    // ─── Lock Screen Settings (Wallpapers, Clock Position, Idle Timer) ──────

    val allLockSceneCandidates: List<String?>
        get() {
            val all = ArrayList<String?>()
            for (s in ALL) all.add(s!!.id)
            for (row in CLASSIC_PHOTOS) all.add("photo:" + row!!.id!!)
            for (row in CLASSIC_GRADIENTS) all.add(row!!.id)
            for (cid in CUSTOM_IDS) all.add(cid)
            all.add(LOCK_CUSTOM_ID)
            all.add(LOCK_FOLDER_SHUFFLE_ID)
            return all
        }

    class Spec(
        val id: String?,
        val titleResource: Int,
        val bgAsset: String?,
        val glassAsset: String?,
        val fgAsset: String? // null for water (uses waterline reflection instead)
        ,
        val waterSplit: Boolean,
        val leftAlign: Boolean,
        val darkClock: Boolean,
        val clockTopU: Float,
        val clockSizeU: Float,
        val clockLeftU: Float,
        val dateTopU: Float,
        val dateLeftU: Float,
        val darkDate: Boolean,
    ) {

        fun title(c: Context?): String? {
            val slot = customSlotFromId(id)
            return if (slot > 1) I18n.resourceString(c, titleResource, Integer.toString(slot))
            else I18n.resourceString(c, titleResource)
        }
    }

    class ClassicWallpaper(val id: String?, val titleResource: Int) {

        fun title(c: Context?): String? {
            return I18n.resourceString(c, titleResource)
        }
    }

    fun customId(slot: Int): String {
        val s = Math.max(1, slot)
        return if (s == 1) CUSTOM_ID else ("custom_" + s)
    }

    fun customSlotToId(slot: Int): String? {
        return customId(slot)
    }

    fun customSlotFromId(id: String?): Int {
        if (id == null) return 0
        if (CUSTOM_ID == id) return 1
        if (id.startsWith("custom_")) {
            try {
                return Math.max(1, Integer.parseInt(id.substring("custom_".length)))
            } catch (ignored: NumberFormatException) {}
        }
        return 0
    }

    fun isCustomId(id: String?): Boolean {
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

    fun isCustomWallpaperSelected(c: Context?): Boolean {
        if (c == null) return false
        for (id in getEnabledSceneIdsRaw(c)) {
            if (customSlotFromId(id) > 0) return true
        }
        return false
    }

    fun isFolderShuffleSelected(c: Context?): Boolean {
        if (c == null) return false
        return getEnabledSceneIdsRaw(c).contains(FOLDER_SHUFFLE_ID)
    }

    fun isRedditWallpaperSelected(c: Context?): Boolean {
        if (c == null) return false
        return getEnabledSceneIdsRaw(c).contains(REDDIT_WALLPAPER_ID)
    }

    fun setSelected(c: Context?, idOrIdx: Any?) {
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

    fun baseSceneId(id: String?): String {
        if (id == null) return ""
        val hash = id.indexOf('#')
        return if (hash >= 0) id.substring(0, hash) else id
    }

    fun byId(rawId: String?): Spec? {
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

    fun createGradientBitmap(gradId: String?, w: Int, h: Int): Bitmap? {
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

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    fun getLook(c: Context?): String? {
        return prefs(c!!)!!.getString("look_mode", LOOK_SCENES)
    }

    fun isScenesLook(c: Context?): Boolean {
        return LOOK_SCENES == getLook(c)
    }

    fun setLook(c: Context?, look: String?) {
        prefs(c!!)!!
            .edit()!!
            .putString("look_mode", if (LOOK_CLASSIC == look) LOOK_CLASSIC else LOOK_SCENES)!!
            .apply()
    }

    fun getDockScalePercent(c: Context?): Int {
        if (c == null) return 100
        val pct = prefs(c)!!.getInt("dock_scale_pct", 100)
        return Math.max(50, Math.min(150, pct))
    }

    fun setDockScalePercent(c: Context?, pct: Int) {
        if (c == null) return
        val clamped = Math.max(50, Math.min(150, pct))
        prefs(c)!!.edit()!!.putInt("dock_scale_pct", clamped)!!.apply()
    }

    fun getDockRows(c: Context?): Int {
        if (c == null) return 1
        val rows = prefs(c)!!.getInt("dock_rows", 1)
        return Math.max(1, Math.min(3, rows))
    }

    fun setDockRows(c: Context?, rows: Int) {
        if (c == null) return
        val clamped = Math.max(1, Math.min(3, rows))
        prefs(c)!!.edit()!!.putInt("dock_rows", clamped)!!.apply()
    }

    fun cycleDockRows(c: Context?): Int {
        val cur = getDockRows(c)
        val next = (cur % 3) + 1
        setDockRows(c, next)
        return next
    }

    fun dockRowsLabel(c: Context?): String {
        val r = getDockRows(c)
        return r.toString() +
            " " +
            I18n.resourceString(c, if (r == 1) R.string.unit_row_one else R.string.unit_row_other)
    }

    fun getAppDockRow(c: Context?, appKey: String?): Int {
        if (c == null || appKey == null || appKey.isEmpty()) return 0
        val r = Profiles.homePrefs(c)!!.getInt(PREFIX_APP_DOCK_ROW + appKey, 0)
        return Math.max(0, Math.min(2, r))
    }

    fun setAppDockRow(c: Context?, appKey: String?, row: Int) {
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

    fun clearAllAppDockRows(c: Context?) {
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

    fun isSmallClockEnabled(c: Context?): Boolean {
        if (c == null) return false
        return prefs(c)!!.getBoolean("scene_small_clock", false)
    }

    fun setSmallClockEnabled(c: Context?, enabled: Boolean) {
        if (c == null) return
        val ed = prefs(c)!!.edit()!!.putBoolean("scene_small_clock", enabled)
        if (
            enabled &&
                CLOCK_POS_DYNAMIC == prefs(c)!!.getString("default_clock_pos", CLOCK_POS_DYNAMIC)
        ) {
            ed!!.putString("default_clock_pos", CLOCK_POS_CENTER)
        }
        ed!!.apply()
    }

    fun isShowGreetingEnabled(c: Context?): Boolean {
        if (c == null) return true
        return prefs(c)!!.getBoolean("show_greeting_line", true)
    }

    fun setShowGreetingEnabled(c: Context?, enabled: Boolean) {
        if (c == null) return
        prefs(c)!!.edit()!!.putBoolean("show_greeting_line", enabled)!!.apply()
    }

    fun getDockScaleFactor(c: Context?): Float {
        return getDockScalePercent(c) / 100f
    }

    fun dockScaleLabel(c: Context?): String {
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

    fun getSceneOrder(c: Context?): List<String?> {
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

    fun setSceneOrder(c: Context?, order: List<String?>) {
        val sb = StringBuilder()
        for (i in order.indices) {
            if (i > 0) sb.append(',')
            sb.append(order.get(i))
        }
        prefs(c!!)!!.edit()!!.putString("scene_order", sb.toString())!!.apply()
    }

    private fun getEnabledSceneIdsRaw(c: Context?): List<String?> {
        val raw = prefs(c!!)!!.getString("scene_enabled", "night,golden,water,fog,dawn")
        val enabled = ArrayList<String?>()
        for (part in raw!!.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
            val p = part.trim({ it <= ' ' })
            if (!p.isEmpty() && !enabled.contains(p)) enabled.add(p)
        }
        return enabled
    }

    fun getEnabledSceneIds(c: Context?): List<String?> {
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

    fun isSceneEnabled(c: Context?, id: String?): Boolean {
        val cSlot = customSlotFromId(id)
        if (cSlot > 0 && !CustomMedia.hasCustomSceneWallpaper(c, cSlot)) return false
        if (
            FOLDER_SHUFFLE_ID == id &&
                !CustomMedia.hasWallpaperShuffleFolder(c, CustomMedia.SCOPE_SCENE)
        )
            return false
        return getEnabledSceneIds(c).contains(id) || getEnabledSceneIdsRaw(c).contains(id)
    }

    fun isAnyCustomSceneEnabled(c: Context?): Boolean {
        if (CustomMedia.isCustomWallpaperEnabled(c, CustomMedia.SCOPE_SCENE)) return true
        val enabled = getEnabledSceneIds(c)
        for (id in enabled) {
            if (customSlotFromId(id) > 0 || FOLDER_SHUFFLE_ID == id || REDDIT_WALLPAPER_ID == id) {
                return true
            }
        }
        return false
    }

    fun enableFolderShuffleScene(c: Context?, enable: Boolean) {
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

    fun enableCustomScene(c: Context?, enable: Boolean) {
        enableCustomScene(c, 1, enable)
    }

    fun enableCustomScene(c: Context?, slot: Int, enable: Boolean) {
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

    // ─── Default Night Scenes Clock Alignment (Dynamic / Left / Center / Right) ───

    fun getDefaultClockPos(c: Context?): String {
        val pos = prefs(c!!)!!.getString("default_clock_pos", CLOCK_POS_DYNAMIC)
        if (CLOCK_POS_LEFT == pos || CLOCK_POS_CENTER == pos || CLOCK_POS_RIGHT == pos) {
            return pos
        }
        if (isSmallClockEnabled(c)) {
            return CLOCK_POS_CENTER
        }
        return CLOCK_POS_DYNAMIC
    }

    fun setDefaultClockPos(c: Context?, pos: String?) {
        prefs(c!!)!!.edit()!!.putString("default_clock_pos", pos)!!.apply()
    }

    fun cycleDefaultClockPos(c: Context?): String? {
        val opts = if (isSmallClockEnabled(c)) CLOCK_POSITIONS else DEFAULT_CLOCK_POSITIONS
        val cur = getDefaultClockPos(c)
        var next: String? = opts[0]
        for (i in opts.indices) {
            if (opts[i] == cur) {
                next = opts[(i + 1) % opts.size]
                break
            }
        }
        setDefaultClockPos(c, next)
        return next
    }

    fun defaultClockPosLabel(c: Context?): String? {
        val pos = getDefaultClockPos(c)
        if (CLOCK_POS_LEFT == pos) return I18n.resourceString(c, R.string.text_align_left)
        if (CLOCK_POS_CENTER == pos) return I18n.resourceString(c, R.string.text_align_center)
        if (CLOCK_POS_RIGHT == pos) return I18n.resourceString(c, R.string.text_align_right)
        return I18n.resourceString(c, R.string.text_align_dynamic)
    }

    // ─── Custom Night Scenes Clock Alignment (Left / Center / Right) ───

    fun getCustomClockPos(c: Context?): String {
        val pos = prefs(c!!)!!.getString("custom_clock_pos", CLOCK_POS_CENTER)
        if (CLOCK_POS_LEFT == pos || CLOCK_POS_RIGHT == pos) return pos
        return CLOCK_POS_CENTER
    }

    fun setCustomClockPos(c: Context?, pos: String?) {
        prefs(c!!)!!.edit()!!.putString("custom_clock_pos", pos)!!.apply()
    }

    fun cycleCustomClockPos(c: Context?): String? {
        val cur = getCustomClockPos(c)
        var next: String? = CLOCK_POS_LEFT
        for (i in CLOCK_POSITIONS.indices) {
            if (CLOCK_POSITIONS[i] == cur) {
                next = CLOCK_POSITIONS[(i + 1) % CLOCK_POSITIONS.size]
                break
            }
        }
        setCustomClockPos(c, next)
        return next
    }

    fun customClockPosLabel(c: Context?): String? {
        val pos = getCustomClockPos(c)
        if (CLOCK_POS_LEFT == pos) return I18n.resourceString(c, R.string.text_align_left)
        if (CLOCK_POS_RIGHT == pos) return I18n.resourceString(c, R.string.text_align_right)
        return I18n.resourceString(c, R.string.text_align_center)
    }

    // ─── Classic Appearance Big Clock & Clock Alignment ───

    fun isClassicBigClockEnabled(c: Context?): Boolean {
        return prefs(c!!)!!.getBoolean("classic_big_clock", true)
    }

    fun setClassicBigClockEnabled(c: Context?, enabled: Boolean) {
        prefs(c!!)!!.edit()!!.putBoolean("classic_big_clock", enabled)!!.apply()
    }

    fun isClassicCompactDockEnabled(c: Context?): Boolean {
        return c != null && prefs(c)!!.getBoolean("classic_compact_dock", false)
    }

    fun setClassicCompactDockEnabled(c: Context?, enabled: Boolean) {
        if (c == null) return
        prefs(c)!!.edit()!!.putBoolean("classic_compact_dock", enabled)!!.apply()
    }

    fun getClockColor(c: Context?): String {
        if (c == null) return CLOCK_COLOR_GLASS
        val v = prefs(c)!!.getString("clock_color", CLOCK_COLOR_GLASS)
        for (col in CLOCK_COLORS) {
            if (col == v) return col!!
        }
        return CLOCK_COLOR_GLASS
    }

    fun setClockColor(c: Context?, col: String?) {
        if (c == null) return
        prefs(c)!!
            .edit()!!
            .putString("clock_color", if (col != null) col else CLOCK_COLOR_GLASS)!!
            .apply()
    }

    fun cycleClockColor(c: Context?): String {
        val cur = getClockColor(c)
        var next: String? = CLOCK_COLORS[0]
        for (i in CLOCK_COLORS.indices) {
            if (CLOCK_COLORS[i] == cur) {
                next = CLOCK_COLORS[(i + 1) % CLOCK_COLORS.size]
                break
            }
        }
        setClockColor(c, next)
        return next!!
    }

    fun clockColorLabel(c: Context?): String? {
        val col = getClockColor(c)
        if (CLOCK_COLOR_WHITE == col) return I18n.resourceString(c, R.string.clock_color_white)
        if (CLOCK_COLOR_GOLD == col) return I18n.resourceString(c, R.string.clock_color_gold)
        if (CLOCK_COLOR_BLUE == col) return I18n.resourceString(c, R.string.clock_color_blue)
        if (CLOCK_COLOR_MINT == col) return I18n.resourceString(c, R.string.clock_color_mint)
        if (CLOCK_COLOR_ROSE == col) return I18n.resourceString(c, R.string.clock_color_rose)
        if (CLOCK_COLOR_VIOLET == col) return I18n.resourceString(c, R.string.clock_color_violet)
        return I18n.resourceString(c, R.string.clock_color_glass)
    }

    private fun clockColorTopArgb(col: String?): Int {
        if (CLOCK_COLOR_GOLD == col) return -0x724
        if (CLOCK_COLOR_BLUE == col) return -0x150801
        if (CLOCK_COLOR_MINT == col) return -0x17000a
        if (CLOCK_COLOR_ROSE == col) return -0x110c
        if (CLOCK_COLOR_VIOLET == col) return -0xa1301
        return -0x1
    }

    private fun clockColorBotArgb(col: String?): Int {
        if (CLOCK_COLOR_GOLD == col) return -0x35a8
        if (CLOCK_COLOR_BLUE == col) return -0x8b3f04
        if (CLOCK_COLOR_MINT == col) return -0x9c1942
        if (CLOCK_COLOR_ROSE == col) return -0x6949
        if (CLOCK_COLOR_VIOLET == col) return -0x4e6804
        return -0x171109
    }

    fun getClassicClockPos(c: Context?): String {
        val pos = prefs(c!!)!!.getString("classic_clock_pos", CLOCK_POS_CENTER)
        if (CLOCK_POS_LEFT == pos || CLOCK_POS_RIGHT == pos) return pos
        return CLOCK_POS_CENTER
    }

    fun setClassicClockPos(c: Context?, pos: String?) {
        prefs(c!!)!!.edit()!!.putString("classic_clock_pos", pos)!!.apply()
    }

    fun cycleClassicClockPos(c: Context?): String? {
        val cur = getClassicClockPos(c)
        var next: String? = CLOCK_POS_LEFT
        for (i in CLOCK_POSITIONS.indices) {
            if (CLOCK_POSITIONS[i] == cur) {
                next = CLOCK_POSITIONS[(i + 1) % CLOCK_POSITIONS.size]
                break
            }
        }
        setClassicClockPos(c, next)
        return next
    }

    fun classicClockPosLabel(c: Context?): String? {
        val pos = getClassicClockPos(c)
        if (CLOCK_POS_LEFT == pos) return I18n.resourceString(c, R.string.text_align_left)
        if (CLOCK_POS_RIGHT == pos) return I18n.resourceString(c, R.string.text_align_right)
        return I18n.resourceString(c, R.string.text_align_center)
    }

    /** Returns false if trying to disable the last remaining active scene. */
    fun toggleScene(c: Context?, id: String?): Boolean {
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

    fun getEnabledLockSceneIds(c: Context?): List<String?> {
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

    fun isLockSceneEnabled(c: Context?, id: String?): Boolean {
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

    fun toggleLockScene(c: Context?, id: String?): Boolean {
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

    fun enableLockScene(c: Context?, id: String?, enable: Boolean) {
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

    private fun saveLockScenes(c: Context?, enabled: List<String?>) {
        val sb = StringBuilder()
        for (i in enabled.indices) {
            if (i > 0) sb.append(',')
            sb.append(enabled.get(i))
        }
        prefs(c!!)!!.edit()!!.putString("lock_scene_enabled", sb.toString())!!.apply()
    }

    fun getLockClockPos(c: Context?): String {
        val pos = prefs(c!!)!!.getString("lock_clock_pos", CLOCK_POS_CENTER)
        if (CLOCK_POS_LEFT == pos || CLOCK_POS_RIGHT == pos) return pos
        return CLOCK_POS_CENTER
    }

    fun setLockClockPos(c: Context?, pos: String?) {
        prefs(c!!)!!.edit()!!.putString("lock_clock_pos", pos)!!.apply()
    }

    fun cycleLockClockPos(c: Context?): String? {
        val cur = getLockClockPos(c)
        var next: String? = CLOCK_POS_LEFT
        for (i in CLOCK_POSITIONS.indices) {
            if (CLOCK_POSITIONS[i] == cur) {
                next = CLOCK_POSITIONS[(i + 1) % CLOCK_POSITIONS.size]
                break
            }
        }
        setLockClockPos(c, next)
        return next
    }

    fun lockClockPosLabel(c: Context?): String? {
        val pos = getLockClockPos(c)
        if (CLOCK_POS_LEFT == pos) return I18n.resourceString(c, R.string.text_left)
        if (CLOCK_POS_RIGHT == pos) return I18n.resourceString(c, R.string.text_right)
        return I18n.resourceString(c, R.string.text_center)
    }

    fun getLockIdleMinutes(c: Context?): Int {
        return Math.max(0, prefs(c!!)!!.getInt("lock_idle_minutes", 0))
    }

    fun setLockIdleMinutes(c: Context?, minutes: Int) {
        prefs(c!!)!!.edit()!!.putInt("lock_idle_minutes", Math.max(0, minutes))!!.apply()
    }

    fun cycleLockIdleMinutes(c: Context?): Int {
        val cur = getLockIdleMinutes(c)
        var next = LOCK_IDLE_OPTIONS[0]
        for (i in LOCK_IDLE_OPTIONS.indices) {
            if (LOCK_IDLE_OPTIONS[i] == cur) {
                next = LOCK_IDLE_OPTIONS[(i + 1) % LOCK_IDLE_OPTIONS.size]
                break
            }
        }
        setLockIdleMinutes(c, next)
        return next
    }

    fun lockIdleLabel(c: Context?): String? {
        val m = getLockIdleMinutes(c)
        if (m <= 0) return I18n.resourceString(c, R.string.status_off)
        return m.toString() + " " + I18n.resourceString(c, R.string.text_min_938b57)
    }

    fun getStaySeconds(c: Context?): Int {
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

    fun cycleStaySeconds(c: Context?): Int {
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

    fun getStayIntervalLabel(c: Context?): String {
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

    /** The small app-name bubble above the focused Night Scenes dock icon. On by default. */
    fun isDockNamesShown(c: Context?): Boolean {
        return prefs(c!!)!!.getBoolean("dock_names", true)
    }

    fun setDockNamesShown(c: Context?, shown: Boolean) {
        prefs(c!!)!!.edit()!!.putBoolean("dock_names", shown)!!.apply()
    }

    fun isClock24h(c: Context?): Boolean {
        return prefs(c!!)!!.getBoolean("clock_24h", false)
    }

    fun setClock24h(c: Context?, is24h: Boolean) {
        prefs(c!!)!!.edit()!!.putBoolean("clock_24h", is24h)!!.apply()
    }

    fun getClockStyle(c: Context?): String? {
        return prefs(c!!)!!.getString("clock_style", CLOCK_STYLE_DUO)
    }

    fun setClockStyle(c: Context?, style: String?) {
        prefs(c!!)!!.edit()!!.putString("clock_style", style)!!.apply()
    }

    fun cycleClockStyle(c: Context?): String? {
        val cur = getClockStyle(c)
        var next: String? = CLOCK_STYLES[0]
        for (i in CLOCK_STYLES.indices) {
            if (CLOCK_STYLES[i] == cur) {
                next = CLOCK_STYLES[(i + 1) % CLOCK_STYLES.size]
                break
            }
        }
        setClockStyle(c, next)
        return next
    }

    fun clockStyleLabel(c: Context?): String? {
        val st = getClockStyle(c)
        if (CLOCK_STYLE_ROUNDED == st) return I18n.resourceString(c, R.string.text_iphone_rounded)
        if (CLOCK_STYLE_TALL == st) return I18n.resourceString(c, R.string.text_tall_glass)
        return I18n.resourceString(c, R.string.text_iphone_duo)
    }

    @Throws(java.io.IOException::class)
    private fun openAssetStream(c: Context, assetPath: String?): InputStream {
        try {
            return c.getAssets()!!.open(assetPath!!)
        } catch (e: java.io.IOException) {
            if (assetPath!!.toLowerCase(Locale.US).endsWith(".jpg")) {
                val webpPath = assetPath.substring(0, assetPath.length - 4) + ".webp"
                try {
                    return c.getAssets()!!.open(webpPath)
                } catch (ignored: java.io.IOException) {}
            }
            return c.getAssets()!!.open(assetPath.replace('/', '\\'))
        }
    }

    fun loadAssetBitmap(c: Context?, assetPath: String?, reqW: Int, reqH: Int): Bitmap? {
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
                    val lower = assetPath.toLowerCase(Locale.US)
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

    /**
     * Multi-layer Scene View that renders the active scene (and crossfades to the next scene),
     * including background, shade gradients, refractive glass clock, waterline reflection,
     * foreground mountain/tree cutouts, and the date + weather line.
     */
    class SceneView(c: Context?) : View(c) {
        private val handler = Handler(Looper.getMainLooper())
        private val cache = HashMap<String?, LoadedScene?>()
        private var activeIds: List<String?> = ArrayList<String?>()
        private var activeIdx = 0
        private var currentId: String? = "night"
        private var prevId: String? = null
        private var crossfade = 1f
        private var fadeAnim: ValueAnimator? = null
        private var listener: OnSceneChangedListener? = null
        private var advanceGen = 0

        private var weatherTemp: String? = null
        private var weatherDesc: String? = null
        private var weatherCode = -1
        var isLockScreenMode = false
            set(lockMode) {
                if (this.isLockScreenMode != lockMode) {
                    field = lockMode
                    this.cachedFrameKey = null
                    syncSettings()
                }
            }

        var isClassicClockOnlyMode = false
            set(clockOnly) {
                if (this.isClassicClockOnlyMode != clockOnly) {
                    field = clockOnly
                    this.cachedFrameKey = null
                    invalidate()
                }
            }

        private var lastMaxResSetting = false
        private var folderFlipCounter = 0

        private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val crossfadePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val clockFillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val clockWetPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val clockFrostPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val clockStrokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val clockShadowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val greetPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val srcRect = Rect()
        private val fullDstRect = Rect()
        private val digitBounds = Rect()
        private val dstRect = RectF()
        private val shaderMatrix = Matrix()

        private var lastNotifiedBg: Bitmap? = null
        private var cachedFrameBmp: Bitmap? = null
        private var cachedFrameKey: String? = null
        private var nextFrameBmp: Bitmap? = null
        private var nextFrameKey: String? = null
        private var lastTickSignature: String? = null

        private val rotateTick =
            object : Runnable {
                public override fun run() {
                    advanceScene()
                }
            }

        private val clockTick =
            object : Runnable {
                public override fun run() {
                    val ctx = getContext()
                    val sig = formatTime(ctx) + "|" + buildGreeting(ctx)
                    if (sig != lastTickSignature) {
                        lastTickSignature = sig
                        invalidate()
                    }
                    val now = System.currentTimeMillis()
                    val delay = 15000L - (now % 15000L)
                    handler.postDelayed(this, Math.max(1000L, delay))
                }
            }

        private var classicWallBmp: Bitmap? = null

        val currentBgBitmap: Bitmap?
            get() {
                val ls = ensureLoaded(currentId)
                return if (ls != null) ls.bg else null
            }

        private val duoClockPath = android.graphics.Path()
        private val duoSubPath = android.graphics.Path()
        private val duoCharPath = android.graphics.Path()
        private val duoScaleMatrix = Matrix()

        fun interface OnSceneChangedListener {
            fun onSceneChanged(currentBgBitmap: Bitmap?)
        }

        private class LoadedScene(val spec: Spec?) {
            var customTs: Long = 0
            var customFgTs: Long = 0
            var ownsBg = true
            var ownsFg = true
            var bg: Bitmap? = null
            var fg: Bitmap? = null
            var glassBaked: Bitmap? = null
            var glassWetBaked: Bitmap? = null
            var glassShader: BitmapShader? = null
            var glassWetShader: BitmapShader? = null
            /**
             * Clock uses the same Liquid Glass look as the dock / cards (custom, classic, reddit,
             * folder walls).
             */
            var dockGlass: Boolean = false
            /** Average luminance behind the clock region (0..1). */
            var clockLum = 0.35f

            fun recycle() {
                if (ownsBg && bg != null && !bg!!.isRecycled()) bg!!.recycle()
                if (ownsFg && fg != null && !fg!!.isRecycled()) fg!!.recycle()
                if (glassBaked != null && !glassBaked!!.isRecycled()) glassBaked!!.recycle()
                if (glassWetBaked != null && !glassWetBaked!!.isRecycled())
                    glassWetBaked!!.recycle()
                bg = null
                fg = null
                glassBaked = null
                glassWetBaked = null
                glassShader = null
                glassWetShader = null
            }
        }

        init {
            bmpPaint.setDither(true)
            shadePaint.setDither(true)
            lastMaxResSetting = CustomMedia.isMaxResolutionWallpaperEnabled(c)
            clockFillPaint.setStyle(Paint.Style.FILL)
            clockWetPaint.setStyle(Paint.Style.FILL)
            clockFrostPaint.setStyle(Paint.Style.FILL)

            clockStrokePaint.setStyle(Paint.Style.STROKE)
            clockStrokePaint.setStrokeCap(Paint.Cap.ROUND)
            clockStrokePaint.setStrokeJoin(Paint.Join.ROUND)

            clockShadowPaint.setStyle(Paint.Style.FILL)

            val textExtraFlags = Paint.SUBPIXEL_TEXT_FLAG or Paint.DITHER_FLAG
            for (tp in
                arrayOf<TextPaint?>(
                    clockFillPaint,
                    clockWetPaint,
                    clockFrostPaint,
                    clockStrokePaint,
                    clockShadowPaint,
                    datePaint,
                    greetPaint,
                )) {
                tp!!.setFlags(tp.getFlags() or textExtraFlags)
            }

            datePaint.setTypeface(Ui.font(c, "semibold"))
            greetPaint.setTypeface(Ui.font(c, "semibold"))
        }

        fun setOnSceneChangedListener(l: OnSceneChangedListener?) {
            this.listener = l
        }

        fun setWeather(temp: String?, desc: String?, code: Int) {
            val changed =
                (this.weatherTemp != temp || this.weatherDesc != desc || this.weatherCode != code)
            this.weatherTemp = temp
            this.weatherDesc = desc
            this.weatherCode = code
            if (changed) invalidate()
        }

        fun setClassicWallpaperBitmap(bmp: Bitmap?) {
            if (this.classicWallBmp != bmp) {
                this.classicWallBmp = bmp
                val old = cache.remove("__classic_wall__")
                if (old != null) old.recycle()
                this.cachedFrameKey = null
                invalidate()
            }
        }

        fun onRedditWallpaperUpdated() {
            val it = cache.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (REDDIT_WALLPAPER_ID == baseSceneId(e.key)) {
                    val ls = e.value
                    if (ls != null) ls.recycle()
                    it.remove()
                }
            }
            ensureLoaded(currentId)
            notifySceneBackdrop()
            cachedFrameKey = null
            invalidate()
        }

        fun syncSettings() {
            advanceGen++
            val c = getContext()
            val maxRes = CustomMedia.isMaxResolutionWallpaperEnabled(c)
            if (this.lastMaxResSetting != maxRes) {
                this.lastMaxResSetting = maxRes
                for (ls in cache.values) {
                    if (ls != null) ls.recycle()
                }
                cache.clear()
                this.cachedFrameKey = null
            }
            val enabled = if (isLockScreenMode) getEnabledLockSceneIds(c) else getEnabledSceneIds(c)
            activeIds = enabled
            val preferKey = if (isLockScreenMode) "prefer_lock_scene_id" else "prefer_scene_id"
            val prefer = prefs(c!!)!!.getString(preferKey, null)
            if (prefer != null) {
                prefs(c)!!.edit()!!.remove(preferKey)!!.apply()
                if (activeIds.contains(prefer)) {
                    currentId = prefer
                    prevId = null
                    crossfade = 1f
                }
            }
            val curBase = baseSceneId(currentId)
            if (!activeIds.contains(curBase)) {
                currentId = activeIds.get(0)
                activeIdx = 0
                prevId = null
                crossfade = 1f
            } else {
                activeIdx = activeIds.indexOf(curBase)
            }
            if (
                (FOLDER_SHUFFLE_ID == baseSceneId(currentId) ||
                    LOCK_FOLDER_SHUFFLE_ID == baseSceneId(currentId) ||
                    REDDIT_WALLPAPER_ID == baseSceneId(currentId))
            ) {
                val old = cache.remove(currentId)
                if (old != null) old.recycle()
            }
            ensureLoaded(currentId)
            evictUnusedScenes()
            notifySceneBackdrop()
            scheduleNextRotation()
            invalidate()
        }

        private fun evictUnusedScenes() {
            val it = cache.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                val k = e.key
                if (k != currentId && k != prevId) {
                    val ls = e.value
                    if (ls != null) ls.recycle()
                    it.remove()
                }
            }
        }

        fun releaseCache() {
            stop()
            for (ls in cache.values) {
                if (ls != null) ls.recycle()
            }
            cache.clear()
            if (cachedFrameBmp != null && !cachedFrameBmp!!.isRecycled()) {
                cachedFrameBmp!!.recycle()
            }
            cachedFrameBmp = null
            cachedFrameKey = null
            if (nextFrameBmp != null && !nextFrameBmp!!.isRecycled()) {
                nextFrameBmp!!.recycle()
            }
            nextFrameBmp = null
            nextFrameKey = null
            lastNotifiedBg = null
        }

        private fun notifySceneBackdrop() {
            if (listener != null) {
                val ls = ensureLoaded(currentId)
                if (ls != null && ls.bg != null && ls.bg != lastNotifiedBg) {
                    lastNotifiedBg = ls.bg
                    listener!!.onSceneChanged(ls.bg)
                }
            }
        }

        fun start() {
            handler.removeCallbacks(clockTick)
            handler.post(clockTick)
            scheduleNextRotation()
        }

        fun stop() {
            advanceGen++
            handler.removeCallbacks(clockTick)
            handler.removeCallbacks(rotateTick)
            if (fadeAnim != null) fadeAnim!!.cancel()
            if (nextFrameBmp != null && !nextFrameBmp!!.isRecycled()) {
                nextFrameBmp!!.recycle()
            }
            nextFrameBmp = null
            nextFrameKey = null
            if (prevId != null) {
                prevId = null
                crossfade = 1f
                evictUnusedScenes()
            }
        }

        private fun canRotate(): Boolean {
            if (isClassicClockOnlyMode) return false
            if (activeIds.size > 1) return true
            for (id in activeIds) {
                val b = baseSceneId(id)
                if (
                    FOLDER_SHUFFLE_ID == b ||
                        LOCK_FOLDER_SHUFFLE_ID == b ||
                        REDDIT_WALLPAPER_ID == b
                ) {
                    return true
                }
            }
            return false
        }

        private fun scheduleNextRotation() {
            handler.removeCallbacks(rotateTick)
            if (canRotate()) {
                var delayMs = getStaySeconds(getContext()) * 1000L
                if (REDDIT_WALLPAPER_ID == baseSceneId(currentId)) {
                    val mins =
                        CustomMedia.getRedditIntervalMinutes(getContext(), CustomMedia.SCOPE_SCENE)
                    delayMs = Math.max(60_000L, mins * 60_000L)
                }
                handler.postDelayed(rotateTick, delayMs)
            }
        }

        fun advanceScene() {
            if (!canRotate()) return
            val gen = ++advanceGen
            activeIdx = (activeIdx + 1) % activeIds.size
            val nextBase = activeIds.get(activeIdx)
            if (REDDIT_WALLPAPER_ID == nextBase) {
                CustomMedia.fetchNextRedditWallpaperAsync(
                    getContext(),
                    CustomMedia.SCOPE_SCENE,
                    {
                        if (gen != advanceGen || !isAttachedToWindow())
                            return@fetchNextRedditWallpaperAsync
                        folderFlipCounter = (folderFlipCounter + 1) % 2
                        prepareAndCrossfade(REDDIT_WALLPAPER_ID + "#" + folderFlipCounter, gen)
                    },
                )
                scheduleNextRotation()
                return
            }
            val nextId: String?
            if (FOLDER_SHUFFLE_ID == nextBase || LOCK_FOLDER_SHUFFLE_ID == nextBase) {
                folderFlipCounter = (folderFlipCounter + 1) % 2
                nextId = nextBase + "#" + folderFlipCounter
                val stale = cache.remove(nextId)
                if (stale != null) stale.recycle()
            } else {
                nextId = nextBase
            }
            prepareAndCrossfade(nextId, gen)
            scheduleNextRotation()
        }

        private fun prepareAndCrossfade(targetId: String?, gen: Int) {
            val w = getWidth()
            val h = getHeight()
            val ctx = getContext()!!.getApplicationContext()
            val maxRes = CustomMedia.isMaxResolutionWallpaperEnabled(ctx)
            val maxDimW = if (maxRes) 4096 else 1920
            val maxDimH = if (maxRes) 4096 else 1080
            val fw = Math.max(1, Math.min(if (w > 0) w else 1920, maxDimW))
            val fh = Math.max(1, Math.min(if (h > 0) h else 1080, maxDimH))
            SCENE_IO.execute({
                if (gen != advanceGen) return@execute
                val nextLs = loadSceneForId(ctx, targetId)
                if (gen != advanceGen || nextLs.bg == null) return@execute
                val targetKey = buildFrameKey(ctx, targetId, fw, fh)
                val cfg = frameBitmapConfig()
                val rendered = Bitmap.createBitmap(fw, fh, cfg)
                drawScene(Canvas(rendered), nextLs, fw, fh, 1f)
                handler.post({
                    if (gen != advanceGen || !isAttachedToWindow()) {
                        if (!rendered.isRecycled()) rendered.recycle()
                        if (!cache.containsValue(nextLs)) nextLs.recycle()
                        return@post
                    }
                    cache.put(targetId, nextLs)
                    prevId = currentId
                    currentId = targetId
                    if (nextFrameBmp != null && !nextFrameBmp!!.isRecycled()) {
                        nextFrameBmp!!.recycle()
                    }
                    nextFrameBmp = rendered
                    nextFrameKey = targetKey
                    notifySceneBackdrop()

                    if (cachedFrameBmp == null || cachedFrameBmp!!.isRecycled()) {
                        cachedFrameBmp = nextFrameBmp
                        cachedFrameKey = nextFrameKey
                        nextFrameBmp = null
                        nextFrameKey = null
                        prevId = null
                        crossfade = 1f
                        evictUnusedScenes()
                        invalidate()
                        return@post
                    }

                    if (fadeAnim != null) fadeAnim!!.cancel()
                    crossfade = 0f
                    fadeAnim = ValueAnimator.ofFloat(0f, 1f)
                    fadeAnim!!.setDuration(1200L)
                    fadeAnim!!.addUpdateListener({ a ->
                        crossfade = (a.getAnimatedValue() as Float?)!!
                        if (crossfade >= 1f) {
                            if (cachedFrameBmp != null && !cachedFrameBmp!!.isRecycled()) {
                                cachedFrameBmp!!.recycle()
                            }
                            cachedFrameBmp = nextFrameBmp
                            cachedFrameKey = nextFrameKey
                            nextFrameBmp = null
                            nextFrameKey = null
                            prevId = null
                            evictUnusedScenes()
                        }
                        invalidate()
                    })
                    fadeAnim!!.start()
                })
            })
        }

        private fun loadSceneForId(c: Context?, id: String?): LoadedScene {
            val base = baseSceneId(id)
            val wb = CustomMedia.getPreferredWallpaperBounds(c)
            val reqW = wb[0]
            val reqH = wb[1]
            val cSlot = customSlotFromId(base)
            if (cSlot > 0) {
                val ts = CustomMedia.getCustomSceneTimestamp(c, cSlot)
                val fgTs = CustomMedia.getCustomSceneForegroundTimestamp(c, cSlot)
                val ls = LoadedScene(byId(base))
                ls.customTs = ts
                ls.customFgTs = fgTs
                ls.ownsBg = false
                ls.ownsFg = false
                ls.bg = CustomMedia.getCustomSceneWallpaper(c, cSlot, reqW, reqH)
                if (ls.bg == null) {
                    ls.ownsBg = true
                    ls.bg = loadAssetBitmap(c, ALL[0]!!.bgAsset, reqW, reqH)
                }
                ls.fg = CustomMedia.getCustomSceneForeground(c, cSlot, reqW, reqH)
                bakeLoadedGlassFromBg(ls, false)
                return ls
            }
            if (REDDIT_WALLPAPER_ID == base) {
                val rBmp =
                    CustomMedia.getRedditWallpaperBitmap(c, CustomMedia.SCOPE_SCENE, reqW, reqH)
                val rTs = CustomMedia.getRedditWallpaperTimestamp(c, CustomMedia.SCOPE_SCENE)
                val ls = LoadedScene(REDDIT_WALLPAPER_SPEC)
                if (rBmp != null && !rBmp.isRecycled()) {
                    ls.customTs = rTs
                    ls.ownsBg = false
                    ls.bg = rBmp
                } else {
                    ls.customTs = -1L
                    ls.ownsBg = true
                    ls.bg = loadAssetBitmap(c, ALL[0]!!.bgAsset, reqW, reqH)
                }
                bakeLoadedGlassFromBg(ls, false)
                return ls
            }
            if (LOCK_CUSTOM_ID == base) {
                val ts = CustomMedia.getCustomLockTimestamp(c)
                val ls = LoadedScene(LOCK_CUSTOM_SPEC)
                ls.customTs = ts
                ls.ownsBg = false
                ls.bg = CustomMedia.getCustomLockWallpaper(c, reqW, reqH)
                if (ls.bg == null) {
                    ls.ownsBg = true
                    ls.bg = loadAssetBitmap(c, ALL[0]!!.bgAsset, reqW, reqH)
                }
                bakeLoadedGlassFromBg(ls, false)
                return ls
            }
            if (FOLDER_SHUFFLE_ID == base || LOCK_FOLDER_SHUFFLE_ID == base) {
                val scope =
                    if (LOCK_FOLDER_SHUFFLE_ID == base) CustomMedia.SCOPE_LOCK
                    else CustomMedia.SCOPE_SCENE
                val spec =
                    if (LOCK_FOLDER_SHUFFLE_ID == base) LOCK_FOLDER_SHUFFLE_SPEC
                    else FOLDER_SHUFFLE_SPEC
                val ls = LoadedScene(spec)
                ls.customTs = System.currentTimeMillis()
                ls.ownsBg = true
                ls.bg = CustomMedia.getNextShuffledFolderBitmap(c, scope, reqW, reqH, true)
                if (ls.bg == null) {
                    ls.bg = loadAssetBitmap(c, ALL[0]!!.bgAsset, reqW, reqH)
                }
                bakeLoadedGlassFromBg(ls, false)
                return ls
            }
            val spec = byId(base)
            val ls = LoadedScene(spec)
            if (base.startsWith("grad:")) {
                ls.bg = createGradientBitmap(base, reqW, reqH)
            } else {
                ls.bg = loadAssetBitmap(c, spec!!.bgAsset, reqW, reqH)
            }
            if (spec!!.fgAsset != null) {
                ls.fg = loadAssetBitmap(c, spec.fgAsset, reqW, reqH)
            }
            if (spec.glassAsset != null) {
                val rawGlass = loadAssetBitmap(c, spec.glassAsset, 480, 270)
                if (rawGlass != null) {
                    ls.glassBaked = bakeGlassTexture(rawGlass, spec.darkClock, false)
                    ls.glassShader =
                        BitmapShader(ls.glassBaked!!, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    if (spec.waterSplit) {
                        ls.glassWetBaked = bakeGlassTexture(rawGlass, false, true)
                        ls.glassWetShader =
                            BitmapShader(
                                ls.glassWetBaked!!,
                                Shader.TileMode.CLAMP,
                                Shader.TileMode.CLAMP,
                            )
                    }
                    rawGlass.recycle()
                }
            } else {
                bakeLoadedGlassFromBg(ls, spec.darkClock)
            }
            return ls
        }

        private fun ensureLoaded(id: String?): LoadedScene {
            val c = getContext()
            if (
                isClassicClockOnlyMode && classicWallBmp != null && !classicWallBmp!!.isRecycled()
            ) {
                var cls = cache.get("__classic_wall__")
                val genId = classicWallBmp!!.getGenerationId()
                if (
                    cls != null &&
                        cls.bg == classicWallBmp &&
                        cls.customTs == genId.toLong() &&
                        cls.glassBaked != null
                ) {
                    return cls
                }
                if (cls != null) cls.recycle()
                cls = LoadedScene(ALL[0])
                cls.customTs = genId.toLong()
                cls.ownsBg = false
                cls.bg = classicWallBmp
                bakeLoadedGlassFromBg(cls, false)
                cache.put("__classic_wall__", cls)
                return cls
            }
            var ls = cache.get(id)
            val base = baseSceneId(id)
            val cSlot = customSlotFromId(base)
            if (cSlot > 0) {
                val ts = CustomMedia.getCustomSceneTimestamp(c, cSlot)
                val fgTs = CustomMedia.getCustomSceneForegroundTimestamp(c, cSlot)
                if (
                    (ls != null &&
                        ls.bg != null &&
                        !ls.bg!!.isRecycled() &&
                        ls.customTs == ts &&
                        ls.customFgTs == fgTs &&
                        (ls.fg == null || !ls.fg!!.isRecycled()))
                ) {
                    return ls
                }
                if (ls != null) ls.recycle()
                ls = loadSceneForId(c, id)
                cache.put(id, ls)
                return ls
            }
            if (REDDIT_WALLPAPER_ID == base) {
                val rBmp =
                    CustomMedia.getRedditWallpaperBitmap(c, CustomMedia.SCOPE_SCENE, 1920, 1080)
                val rTs = CustomMedia.getRedditWallpaperTimestamp(c, CustomMedia.SCOPE_SCENE)
                if (
                    (ls != null &&
                        ls.bg != null &&
                        !ls.bg!!.isRecycled() &&
                        (((rBmp != null && ls.bg == rBmp && ls.customTs == rTs) ||
                            (rBmp == null && ls.customTs == -1L))))
                ) {
                    return ls
                }
                if (ls != null) ls.recycle()
                ls = LoadedScene(REDDIT_WALLPAPER_SPEC)
                if (rBmp != null && !rBmp.isRecycled()) {
                    ls.customTs = rTs
                    ls.ownsBg = false
                    ls.bg = rBmp
                } else {
                    ls.customTs = -1L
                    ls.ownsBg = true
                    ls.bg = loadAssetBitmap(c, ALL[0]!!.bgAsset, 1920, 1080)
                    CustomMedia.fetchNextRedditWallpaperAsync(
                        c,
                        CustomMedia.SCOPE_SCENE,
                        {
                            cache.remove(id)
                            cachedFrameKey = null
                            notifySceneBackdrop()
                            invalidate()
                        },
                    )
                }
                bakeLoadedGlassFromBg(ls, false)
                cache.put(id, ls)
                return ls
            }
            if (LOCK_CUSTOM_ID == base) {
                val ts = CustomMedia.getCustomLockTimestamp(c)
                if (ls != null && ls.bg != null && !ls.bg!!.isRecycled() && ls.customTs == ts) {
                    return ls
                }
                if (ls != null) ls.recycle()
                ls = loadSceneForId(c, id)
                cache.put(id, ls)
                return ls
            }
            if (FOLDER_SHUFFLE_ID == base || LOCK_FOLDER_SHUFFLE_ID == base) {
                if (ls != null && ls.bg != null && !ls.bg!!.isRecycled()) {
                    return ls
                }
                ls = loadSceneForId(c, id)
                cache.put(id, ls)
                return ls
            }
            if (ls != null && ls.bg != null && !ls.bg!!.isRecycled()) return ls
            ls = loadSceneForId(c, id)
            cache.put(id, ls)
            return ls
        }

        private fun frameBitmapConfig(): Bitmap.Config {
            return if (
                (isClassicClockOnlyMode ||
                    CustomMedia.isMaxResolutionWallpaperEnabled(getContext()))
            )
                Bitmap.Config.ARGB_8888
            else Bitmap.Config.RGB_565
        }

        private fun buildFrameKey(ctx: Context?, sceneId: String?, fw: Int, fh: Int): String {
            val cSlot = Math.max(1, customSlotFromId(baseSceneId(sceneId)))
            return (sceneId +
                "|" +
                isLockScreenMode +
                "|" +
                isClassicClockOnlyMode +
                "|" +
                CustomMedia.isMaxResolutionWallpaperEnabled(ctx) +
                "|" +
                isSmallClockEnabled(ctx) +
                "|" +
                formatTime(ctx) +
                "|" +
                I18n.formatSceneDate(ctx, Date()) +
                "|" +
                (if (isLockScreenMode) "" else (if (weatherTemp != null) weatherTemp else "")) +
                "|" +
                (if (isLockScreenMode) "" else (if (weatherDesc != null) weatherDesc else "")) +
                "|" +
                (if (isLockScreenMode) -1 else weatherCode) +
                "|" +
                getClockStyle(ctx) +
                "|" +
                getClockColor(ctx) +
                "|" +
                getDefaultClockPos(ctx) +
                "|" +
                getCustomClockPos(ctx) +
                "|" +
                getClassicClockPos(ctx) +
                "|" +
                getLockClockPos(ctx) +
                "|" +
                CustomMedia.getCustomSceneTimestamp(ctx, cSlot) +
                "|" +
                CustomMedia.getCustomSceneForegroundTimestamp(ctx, cSlot) +
                "|" +
                CustomMedia.getRedditWallpaperTimestamp(ctx, CustomMedia.SCOPE_SCENE) +
                "|" +
                (if (classicWallBmp != null && !classicWallBmp!!.isRecycled())
                    classicWallBmp!!.getGenerationId()
                else 0) +
                "|" +
                CustomMedia.getCustomLockTimestamp(ctx) +
                "|" +
                isShowGreetingEnabled(ctx) +
                "|" +
                buildGreeting(ctx) +
                "|" +
                fw +
                "x" +
                fh)
        }

        protected override fun onDraw(canvas: Canvas) {
            val w = getWidth()
            val h = getHeight()
            if (w <= 0 || h <= 0) return
            fullDstRect.set(0, 0, w, h)

            if (
                (prevId != null &&
                    crossfade < 1f &&
                    !isClassicClockOnlyMode &&
                    cachedFrameBmp != null &&
                    !cachedFrameBmp!!.isRecycled() &&
                    nextFrameBmp != null &&
                    !nextFrameBmp!!.isRecycled())
            ) {
                bmpPaint.setAlpha(255)
                canvas.drawBitmap(cachedFrameBmp!!, null, fullDstRect, bmpPaint)
                crossfadePaint.setAlpha(Math.round(255 * crossfade))
                canvas.drawBitmap(nextFrameBmp!!, null, fullDstRect, crossfadePaint)
                return
            }

            val cur = ensureLoaded(currentId)
            if (cur != null) {
                if (isClassicClockOnlyMode) {
                    drawScene(canvas, cur, w, h, 1f)
                    return
                }
                val maxRes = CustomMedia.isMaxResolutionWallpaperEnabled(getContext())
                val fw = if (maxRes) Math.min(w, 4096) else Math.min(w, 1920)
                val fh = if (maxRes) Math.min(h, 4096) else Math.min(h, 1080)
                val cfg = frameBitmapConfig()
                val frameKey = buildFrameKey(getContext(), currentId, fw, fh)
                if (
                    (frameKey != cachedFrameKey ||
                        cachedFrameBmp == null ||
                        cachedFrameBmp!!.isRecycled() ||
                        cachedFrameBmp!!.getWidth() != fw ||
                        cachedFrameBmp!!.getHeight() != fh ||
                        cachedFrameBmp!!.getConfig() != cfg)
                ) {
                    if (
                        (cachedFrameBmp == null ||
                            cachedFrameBmp!!.isRecycled() ||
                            cachedFrameBmp!!.getWidth() != fw ||
                            cachedFrameBmp!!.getHeight() != fh ||
                            cachedFrameBmp!!.getConfig() != cfg)
                    ) {
                        if (cachedFrameBmp != null && !cachedFrameBmp!!.isRecycled())
                            cachedFrameBmp!!.recycle()
                        cachedFrameBmp = Bitmap.createBitmap(fw, fh, cfg)
                    } else if (cfg == Bitmap.Config.ARGB_8888) {
                        cachedFrameBmp!!.eraseColor(Color.TRANSPARENT)
                    }
                    val off = Canvas(cachedFrameBmp!!)
                    drawScene(off, cur, fw, fh, 1f)
                    cachedFrameKey = frameKey
                }
                bmpPaint.setAlpha(255)
                canvas.drawBitmap(cachedFrameBmp!!, null, fullDstRect, bmpPaint)
            }
        }

        private fun drawScene(canvas: Canvas?, ls: LoadedScene, w: Int, h: Int, alpha: Float) {
            if (ls.bg == null) return
            val alphaInt = Math.round(255 * Math.max(0f, Math.min(1f, alpha)))
            val layerSave = alphaInt < 255
            if (layerSave) {
                canvas!!.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), alphaInt)
            }

            val sp = ls.spec
            if (!isClassicClockOnlyMode) {
                // 1. Background image (center-crop)
                drawCenterCrop(canvas!!, ls.bg!!, w, h)

                // 2. Scene shade gradient
                if ("water" == sp!!.id) {
                    shadePaint.setShader(
                        LinearGradient(
                            0f,
                            0f,
                            0f,
                            h.toFloat(),
                            intArrayOf(
                                Color.argb(56, 14, 22, 40),
                                Color.argb(15, 14, 22, 40),
                                Color.argb(128, 0, 0, 0),
                            ),
                            floatArrayOf(0f, 0.45f, 1f),
                            Shader.TileMode.CLAMP,
                        )
                    )
                } else if ("dawn" == sp.id) {
                    shadePaint.setShader(
                        LinearGradient(
                            0f,
                            0f,
                            0f,
                            h.toFloat(),
                            intArrayOf(
                                Color.argb(66, 30, 18, 12),
                                Color.argb(20, 30, 18, 12),
                                Color.argb(128, 0, 0, 0),
                            ),
                            floatArrayOf(0f, 0.42f, 1f),
                            Shader.TileMode.CLAMP,
                        )
                    )
                } else {
                    shadePaint.setShader(
                        LinearGradient(
                            0f,
                            0f,
                            0f,
                            h.toFloat(),
                            intArrayOf(
                                Color.TRANSPARENT,
                                Color.TRANSPARENT,
                                Color.argb(128, 0, 0, 0),
                            ),
                            floatArrayOf(0f, 0.60f, 1f),
                            Shader.TileMode.CLAMP,
                        )
                    )
                }
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shadePaint)
            }

            // 3. Giant Glass Clock (iPhone Duo / Rounded / Tall Glass)
            val u = Math.min(w / 960f, h / 540f)
            val ctx = getContext()
            val style = getClockStyle(ctx)
            val isDuo = CLOCK_STYLE_DUO == style
            val isRounded = CLOCK_STYLE_ROUNDED == style

            val tf =
                if (isDuo) Ui.font(ctx, "clock_duo")
                else if (isRounded) Ui.font(ctx, "clock_rounded") else Ui.font(ctx, "clock")
            clockFillPaint.setTypeface(tf)
            clockWetPaint.setTypeface(tf)
            clockFrostPaint.setTypeface(tf)
            clockStrokePaint.setTypeface(tf)
            clockShadowPaint.setTypeface(tf)

            if (android.os.Build.VERSION.SDK_INT >= 26) {
                val varSettings = if (isDuo) "'wght' 345, 'wdth' 75" else null
                clockFillPaint.setFontVariationSettings(varSettings)
                clockWetPaint.setFontVariationSettings(varSettings)
                clockFrostPaint.setFontVariationSettings(varSettings)
                clockStrokePaint.setFontVariationSettings(varSettings)
                clockShadowPaint.setFontVariationSettings(varSettings)
            }

            val cornerFx = if (isDuo) android.graphics.CornerPathEffect(3.8f * u) else null
            clockFillPaint.setPathEffect(cornerFx)
            clockWetPaint.setPathEffect(cornerFx)
            clockFrostPaint.setPathEffect(cornerFx)
            clockStrokePaint.setPathEffect(cornerFx)
            clockShadowPaint.setPathEffect(cornerFx)

            val timeStr = formatTime(ctx)
            val baseClockSizeU = if (isClassicClockOnlyMode) 186f else sp!!.clockSizeU
            val clockPx =
                (if (isRounded) baseClockSizeU * 0.78f
                else if (isDuo) baseClockSizeU * 0.84f else baseClockSizeU) * u
            val scaleY = if (isRounded) 1.24f else if (isDuo) 1.24f else 1.0f
            val letterSp = if (isDuo) 0.01f else if (isRounded) -0.01f else -0.02f

            clockFillPaint.setTextSize(clockPx)
            clockFillPaint.setLetterSpacing(letterSp)
            clockWetPaint.setTextSize(clockPx)
            clockWetPaint.setLetterSpacing(letterSp)
            clockFrostPaint.setTextSize(clockPx)
            clockFrostPaint.setLetterSpacing(letterSp)
            clockStrokePaint.setTextSize(clockPx)
            clockStrokePaint.setLetterSpacing(letterSp)
            clockShadowPaint.setTextSize(clockPx)
            clockShadowPaint.setLetterSpacing(letterSp)

            val greetPx = 12.5f * u
            val datePx = 13.5f * u
            val defClockPos = getDefaultClockPos(ctx)
            val useUserClockPos: Boolean
            val activeClockPos: String?
            if (isLockScreenMode) {
                useUserClockPos = true
                activeClockPos = getLockClockPos(ctx)
            } else if (isClassicClockOnlyMode) {
                useUserClockPos = true
                activeClockPos = getClassicClockPos(ctx)
            } else if (isCustomId(sp!!.id)) {
                useUserClockPos = true
                activeClockPos = getCustomClockPos(ctx)
            } else if (CLOCK_POS_DYNAMIC != defClockPos) {
                useUserClockPos = true
                activeClockPos = defClockPos
            } else {
                useUserClockPos = false
                activeClockPos = CLOCK_POS_CENTER
            }

            val smallClockMode =
                !isClassicClockOnlyMode && !isLockScreenMode && isSmallClockEnabled(ctx)
            val isRightAligned =
                !isLockScreenMode && useUserClockPos && CLOCK_POS_RIGHT == activeClockPos
            val topOffsetU = if (isRightAligned) 62f else 19f
            val baseDateTopU =
                if ((isClassicClockOnlyMode || smallClockMode)) 45f else sp!!.dateTopU
            val baseClockTopU = if (isClassicClockOnlyMode) 68f else sp!!.clockTopU
            val dateBaselineY = Math.max((46f + topOffsetU) * u, (baseDateTopU + topOffsetU) * u)
            val greetBaselineY = dateBaselineY - (18.5f * u)

            clockFillPaint.getTextBounds("0847", 0, 4, digitBounds)
            val rawCapH = Math.max(clockPx * 0.68f, (-digitBounds.top).toFloat())
            val visualCapH = rawCapH * scaleY
            val minClockTopY = dateBaselineY + (14f * u)
            val clockVisualTopY = Math.max((baseClockTopU + topOffsetU) * u, minClockTopY)
            val baselineY = clockVisualTopY + visualCapH

            val textW = measureClockWidth(timeStr, clockFillPaint, u, isDuo || isRounded)
            val clockX: Float
            if (useUserClockPos) {
                if (CLOCK_POS_LEFT == activeClockPos) {
                    clockX = 48f * u
                } else if (CLOCK_POS_RIGHT == activeClockPos) {
                    clockX = w.toFloat() - textW - (48f * u)
                } else {
                    clockX = (w - textW) * 0.5f
                }
            } else {
                clockX = if (sp!!.leftAlign) (sp.clockLeftU * u) else ((w - textW) * 0.5f)
            }

            val clockColor = getClockColor(ctx)
            val customColor = CLOCK_COLOR_GLASS != clockColor
            val topGradY = baselineY - visualCapH
            val darkClk = !isClassicClockOnlyMode && sp!!.darkClock

            if (customColor) {
                val colorGrad =
                    LinearGradient(
                        0f,
                        topGradY,
                        0f,
                        baselineY,
                        clockColorTopArgb(clockColor),
                        clockColorBotArgb(clockColor),
                        Shader.TileMode.CLAMP,
                    )
                clockFillPaint.setShader(colorGrad)
                clockWetPaint.setShader(colorGrad)
                clockFrostPaint.setShader(
                    LinearGradient(
                        0f,
                        topGradY,
                        0f,
                        topGradY + visualCapH * 0.45f,
                        Color.argb(0x2E, 255, 255, 255),
                        Color.argb(0, 255, 255, 255),
                        Shader.TileMode.CLAMP,
                    )
                )
                clockStrokePaint.setStrokeWidth(Math.max(1.8f, (if (isDuo) 2.2f else 1.5f) * u))
                clockStrokePaint.setShader(
                    LinearGradient(
                        0f,
                        topGradY,
                        0f,
                        baselineY,
                        intArrayOf(Color.argb(245, 255, 255, 255), Color.argb(190, 255, 255, 255)),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                clockShadowPaint.setColor(Color.argb(88, 0, 0, 0))
            } else {
                if (ls.glassShader != null && ls.glassBaked != null) {
                    shaderMatrix.reset()
                    shaderMatrix.setScale(
                        w.toFloat() / ls.glassBaked!!.getWidth(),
                        h.toFloat() / ls.glassBaked!!.getHeight(),
                    )
                    ls.glassShader!!.setLocalMatrix(shaderMatrix)
                    clockFillPaint.setShader(ls.glassShader)
                } else {
                    clockFillPaint.setShader(null)
                }
                clockWetPaint.setShader(null)

                clockFrostPaint.setShader(
                    LinearGradient(
                        0f,
                        topGradY,
                        0f,
                        baselineY,
                        if (darkClk)
                            intArrayOf(
                                Color.argb(38, 255, 255, 255),
                                Color.argb(68, 255, 255, 255),
                                Color.argb(118, 255, 255, 255),
                            )
                        else
                            intArrayOf(
                                Color.argb(52, 218, 224, 255),
                                Color.argb(86, 236, 232, 255),
                                Color.argb(138, 255, 242, 252),
                            ),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )

                clockStrokePaint.setStrokeWidth(Math.max(1.7f, (if (isDuo) 2.1f else 1.2f) * u))
                clockStrokePaint.setShader(
                    LinearGradient(
                        0f,
                        topGradY,
                        0f,
                        baselineY,
                        if (darkClk)
                            intArrayOf(
                                Color.argb(210, 255, 255, 255),
                                Color.argb(160, 255, 255, 255),
                                Color.argb(230, 255, 255, 255),
                            )
                        else
                            intArrayOf(
                                Color.argb(228, 244, 248, 255),
                                Color.argb(185, 232, 236, 255),
                                Color.argb(250, 255, 255, 255),
                            ),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                clockShadowPaint.setColor(Color.argb(42, 0, 0, 0))

                if (ls.dockGlass && (isClassicClockOnlyMode || ls.fg == null)) {
                    // Dock / card Liquid Glass: soft top glow + diagonal specular rim that catches
                    // light on
                    // the top-left edge and fades down the sides (same as
                    // MainActivity.LiquidGlass).
                    clockFrostPaint.setShader(
                        LinearGradient(
                            0f,
                            topGradY,
                            0f,
                            topGradY + visualCapH * 0.55f,
                            Color.argb(0x1F, 255, 255, 255),
                            Color.argb(0, 255, 255, 255),
                            Shader.TileMode.CLAMP,
                        )
                    )
                    val brightBehind = ls.clockLum >= 0.45f
                    val k = if (brightBehind) 255 else 235
                    clockStrokePaint.setStrokeWidth(Math.max(1.6f, (if (isDuo) 2.0f else 1.6f) * u))
                    clockStrokePaint.setShader(
                        LinearGradient(
                            clockX,
                            topGradY,
                            clockX + textW,
                            baselineY,
                            intArrayOf(
                                Color.argb(k, 255, 255, 255),
                                Color.argb(Math.round(k * 0.55f), 255, 255, 255),
                                Color.argb(Math.round(k * 0.32f), 255, 255, 255),
                                Color.argb(Math.round(k * 0.42f), 255, 255, 255),
                                Color.argb(Math.round(k * 0.85f), 255, 255, 255),
                            ),
                            floatArrayOf(0f, 0.22f, 0.5f, 0.78f, 1f),
                            Shader.TileMode.CLAMP,
                        )
                    )
                    clockShadowPaint.setColor(Color.argb(if (brightBehind) 34 else 46, 0, 0, 0))
                }
            }

            if (!smallClockMode) {
                if (!isClassicClockOnlyMode && sp!!.waterSplit) {
                    val waterY = h * 0.55f
                    canvas!!.save()
                    canvas.clipRect(0f, 0f, w.toFloat(), waterY)
                    drawStylizedClock(
                        canvas,
                        timeStr,
                        clockX,
                        baselineY,
                        scaleY,
                        rawCapH,
                        clockPx,
                        u,
                        isDuo,
                        isRounded,
                        false,
                        ls,
                        darkClk,
                        customColor,
                    )
                    canvas.restore()

                    canvas.save()
                    canvas.clipRect(0f, waterY, w.toFloat(), h.toFloat())
                    if (!customColor && ls.glassWetShader != null && ls.glassWetBaked != null) {
                        shaderMatrix.reset()
                        shaderMatrix.setScale(
                            w.toFloat() / ls.glassWetBaked!!.getWidth(),
                            h.toFloat() / ls.glassWetBaked!!.getHeight(),
                        )
                        ls.glassWetShader!!.setLocalMatrix(shaderMatrix)
                        clockWetPaint.setShader(ls.glassWetShader)
                    }
                    drawStylizedClock(
                        canvas,
                        timeStr,
                        clockX,
                        baselineY,
                        scaleY,
                        rawCapH,
                        clockPx,
                        u,
                        isDuo,
                        isRounded,
                        true,
                        ls,
                        darkClk,
                        customColor,
                    )
                    canvas.restore()
                } else {
                    drawStylizedClock(
                        canvas,
                        timeStr,
                        clockX,
                        baselineY,
                        scaleY,
                        rawCapH,
                        clockPx,
                        u,
                        isDuo,
                        isRounded,
                        false,
                        ls,
                        darkClk,
                        customColor,
                    )
                }
            }

            // 4. Foreground cutout (mountain ridge / volcano / fog hills / rainforest canopy)
            if (!isClassicClockOnlyMode && ls.fg != null) {
                drawCenterCrop(canvas!!, ls.fg!!, w, h)
            }

            // 5. Line 1 (Greeting with person name) + Line 2 (Date & Weather) above the clock
            val darkDt = !isClassicClockOnlyMode && sp!!.darkDate
            if (isShowGreetingEnabled(ctx)) {
                val greeting = buildGreeting(ctx)
                greetPaint.setTextSize(greetPx)
                greetPaint.setLetterSpacing(0.015f)
                if (darkDt) {
                    greetPaint.setColor(Color.argb(185, 22, 32, 29))
                    greetPaint.clearShadowLayer()
                } else {
                    greetPaint.setColor(Color.argb(215, 240, 242, 248))
                    greetPaint.setShadowLayer(7f * u, 0f, 1.5f * u, Color.argb(135, 0, 0, 0))
                }
                val greetW = greetPaint.measureText(greeting)
                val greetX: Float
                if (useUserClockPos || smallClockMode) {
                    if (CLOCK_POS_LEFT == activeClockPos) {
                        greetX = 52f * u
                    } else if (CLOCK_POS_RIGHT == activeClockPos) {
                        greetX = w.toFloat() - greetW - (52f * u)
                    } else {
                        greetX = (w - greetW) * 0.5f
                    }
                } else {
                    greetX = if (sp!!.leftAlign) (sp.dateLeftU * u) else ((w - greetW) * 0.5f)
                }
                canvas!!.drawText(greeting!!, greetX, greetBaselineY, greetPaint)
            }

            val dateStr = I18n.formatSceneDate(ctx, Date())
            var fullHeader: String? = dateStr
            if (weatherTemp != null && !weatherTemp!!.isEmpty()) {
                val wxDesc =
                    if (weatherDesc != null && !weatherDesc!!.isEmpty()) " " + weatherDesc!! else ""
                fullHeader = dateStr + "   ·   " + weatherTemp + wxDesc
            }
            datePaint.setTextSize(datePx)
            datePaint.setLetterSpacing(0.01f)
            if (darkDt) {
                datePaint.setColor(Color.argb(225, 22, 32, 29))
                datePaint.clearShadowLayer()
            } else {
                datePaint.setColor(Color.argb(246, 248, 248, 252))
                datePaint.setShadowLayer(8f * u, 0f, 1.5f * u, Color.argb(145, 0, 0, 0))
            }
            val dateW = datePaint.measureText(fullHeader)
            val dateX: Float
            if (useUserClockPos || smallClockMode) {
                if (CLOCK_POS_LEFT == activeClockPos) {
                    dateX = 52f * u
                } else if (CLOCK_POS_RIGHT == activeClockPos) {
                    dateX = w.toFloat() - dateW - (52f * u)
                } else {
                    dateX = (w - dateW) * 0.5f
                }
            } else {
                dateX = if (sp!!.leftAlign) (sp.dateLeftU * u) else ((w - dateW) * 0.5f)
            }
            canvas!!.drawText(fullHeader!!, dateX, dateBaselineY, datePaint)

            if (smallClockMode) {
                val smallClockPx = datePx + (2f * u)
                datePaint.setTextSize(smallClockPx)
                datePaint.setLetterSpacing(0.02f)
                val smallW = datePaint.measureText(timeStr)
                val smallX: Float
                if (CLOCK_POS_LEFT == activeClockPos) {
                    smallX = 52f * u
                } else if (CLOCK_POS_RIGHT == activeClockPos) {
                    smallX = w.toFloat() - smallW - (52f * u)
                } else {
                    smallX = (w - smallW) * 0.5f
                }
                val smallY = dateBaselineY + (21f * u)
                canvas.drawText(timeStr, smallX, smallY, datePaint)
                datePaint.setTextSize(datePx)
                datePaint.setLetterSpacing(0.01f)
            }

            if (layerSave) {
                canvas.restore()
            }
        }

        private fun appendDuoTextPath(
            paint: TextPaint?,
            str: String,
            destX: Float,
            baselineY: Float,
            scaleY: Float,
            outPath: android.graphics.Path?,
        ) {
            duoSubPath.reset()
            val len = str.length
            val cBounds = RectF()
            for (i in 0 until len) {
                val advX = if (i == 0) 0f else paint!!.measureText(str, 0, i)
                val ch = str.get(i)
                duoCharPath.reset()
                paint!!.getTextPath(str, i, i + 1, advX, baselineY, duoCharPath)
                if (ch != '0' && ch != '8') {
                    try {
                        val pm = android.graphics.PathMeasure(duoCharPath, false)
                        val contours = ArrayList<android.graphics.Path?>()
                        var smallestIdx = -1
                        var smallestArea = java.lang.Float.MAX_VALUE
                        do {
                            val cp = android.graphics.Path()
                            if (pm.getSegment(0f, pm.getLength(), cp, true)) {
                                cp.close()
                                cp.computeBounds(cBounds, true)
                                val area = cBounds.width() * cBounds.height()
                                if (area > 0f && area < smallestArea) {
                                    smallestArea = area
                                    smallestIdx = contours.size
                                }
                                contours.add(cp)
                            }
                        } while (pm.nextContour())

                        if (contours.size > 1) {
                            val hasHole = (ch == '6' || ch == '9')
                            val merged = android.graphics.Path()
                            var first = true
                            for (c in contours.indices) {
                                if (hasHole && c == smallestIdx) continue
                                if (first) {
                                    merged.set(contours.get(c)!!)
                                    first = false
                                } else {
                                    merged.op(contours.get(c)!!, android.graphics.Path.Op.UNION)
                                }
                            }
                            if (hasHole && smallestIdx >= 0) {
                                merged.op(
                                    contours.get(smallestIdx)!!,
                                    android.graphics.Path.Op.DIFFERENCE,
                                )
                            }
                            if (!first) {
                                duoCharPath.set(merged)
                            }
                        }
                    } catch (ignored: Exception) {}
                }
                duoSubPath.addPath(duoCharPath)
            }
            duoScaleMatrix.reset()
            duoScaleMatrix.setScale(DUO_SCALE_X, scaleY, 0f, baselineY)
            duoScaleMatrix.postTranslate(destX, 0f)
            duoSubPath.transform(duoScaleMatrix)
            outPath!!.addPath(duoSubPath)
        }

        private fun measureClockWidth(
            timeStr: String?,
            paint: TextPaint?,
            u: Float,
            customColon: Boolean,
        ): Float {
            if (!customColon) return paint!!.measureText(timeStr)
            val colonIdx = timeStr!!.indexOf(':')
            if (colonIdx < 0) return paint!!.measureText(timeStr)
            val hrs = timeStr.substring(0, colonIdx)
            val mins = timeStr.substring(colonIdx + 1)
            val isDuo = paint!!.getPathEffect() != null
            val sx = if (isDuo) DUO_SCALE_X else 1f
            val colonSpace = (if (isDuo) 20f else 22f) * u
            return (paint.measureText(hrs) + paint.measureText(mins)) * sx + colonSpace
        }

        /**
         * Renders the clock in iPhone Duo (frosted translucent glass slab + crisp specular rim
         * matching duo.png), iPhone Rounded, or Tall Glass style, with solid circular frosted-glass
         * colon dots.
         */
        private fun drawStylizedClock(
            canvas: Canvas?,
            timeStr: String?,
            startX: Float,
            baselineY: Float,
            scaleY: Float,
            rawCapH: Float,
            clockPx: Float,
            u: Float,
            isDuo: Boolean,
            isRounded: Boolean,
            wet: Boolean,
            ls: LoadedScene?,
            darkClock: Boolean,
            customColor: Boolean,
        ) {
            val fillP = if (wet) clockWetPaint else clockFillPaint
            val colonIdx = if ((isDuo || isRounded)) timeStr!!.indexOf(':') else -1
            val isUncoveredBg = isClassicClockOnlyMode || ls == null || ls.fg == null

            if (!customColor && !wet && isUncoveredBg && ls != null && ls.dockGlass) {
                drawDockGlassClock(
                    canvas,
                    timeStr,
                    startX,
                    baselineY,
                    scaleY,
                    rawCapH,
                    clockPx,
                    u,
                    isDuo,
                    colonIdx,
                    fillP,
                )
                return
            }

            if (isDuo && colonIdx >= 0) {
                // iPhone Duo Lock Screen Clock (matching duo.png 12:08):
                // Bahnschrift Condensed ('wght' 345, 'wdth' 75) unified via Path.Op.UNION, scaled
                // to tall narrow
                // iOS Duo proportions, with rounded corners and true-circle colon dots.
                val hrs = timeStr!!.substring(0, colonIdx)
                val mins = timeStr.substring(colonIdx + 1)
                val hrsW = fillP.measureText(hrs) * DUO_SCALE_X
                val colonSpace = 20f * u
                val colonCx = startX + hrsW + colonSpace * 0.5f
                val minsX = startX + hrsW + colonSpace

                duoClockPath.reset()
                appendDuoTextPath(fillP, hrs, startX, baselineY, scaleY, duoClockPath)
                appendDuoTextPath(fillP, mins, minsX, baselineY, scaleY, duoClockPath)

                val visualCapH = rawCapH * scaleY
                val dotR = visualCapH * 0.048f
                val dotY1 = baselineY - visualCapH * 0.65f
                val dotY2 = baselineY - visualCapH * 0.36f
                duoClockPath.addCircle(colonCx, dotY1, dotR, android.graphics.Path.Direction.CW)
                duoClockPath.addCircle(colonCx, dotY2, dotR, android.graphics.Path.Direction.CW)

                if (!wet) {
                    clockShadowPaint.setAlpha(if (isUncoveredBg) 74 else 38)
                    canvas!!.save()
                    canvas.translate(0f, 3f * u)
                    canvas.drawPath(duoClockPath, clockShadowPaint)
                    canvas.restore()
                }

                // 1. Refractive blurred background glass fill inside the numerals & colon dots
                fillP.setAlpha(if (wet) 155 else (if (isUncoveredBg) 242 else 215))
                canvas!!.drawPath(duoClockPath, fillP)

                // 2. Balanced frosted translucent gradient fill: bright enough to read clearly over
                // any
                //    custom or classic wallpaper while letting the blurred background colors shine
                // through.
                clockFrostPaint.setAlpha(if (wet) 120 else (if (isUncoveredBg) 152 else 235))
                canvas.drawPath(duoClockPath, clockFrostPaint)
                if (isUncoveredBg && !wet) {
                    clockStrokePaint.setStrokeWidth(Math.max(1.4f, 1.55f * u))
                    clockStrokePaint.setAlpha(150)
                    canvas.drawPath(duoClockPath, clockStrokePaint)
                }
                return
            }

            canvas!!.save()
            if (scaleY != 1f) {
                canvas.scale(1f, scaleY, startX, baselineY)
            }

            if (colonIdx < 0) {
                // Tall Glass mode
                if (!wet) {
                    clockShadowPaint.setAlpha(if (isUncoveredBg) 68 else 42)
                    canvas.drawText(timeStr!!, startX, baselineY + 4f * u, clockShadowPaint)
                }
                fillP.setAlpha(if (wet) 158 else 255)
                canvas.drawText(timeStr!!, startX, baselineY, fillP)
                if (isUncoveredBg && !wet) {
                    clockFrostPaint.setAlpha(120)
                    canvas.drawText(timeStr, startX, baselineY, clockFrostPaint)
                }
                clockStrokePaint.setAlpha(if (wet) 60 else (if (isUncoveredBg) 145 else 140))
                canvas.drawText(timeStr, startX, baselineY, clockStrokePaint)
                canvas.restore()
                return
            }

            val hrs = timeStr!!.substring(0, colonIdx)
            val mins = timeStr.substring(colonIdx + 1)
            val hrsW = fillP.measureText(hrs)
            val colonSpace = 24f * u
            val colonCx = startX + hrsW + colonSpace * 0.5f
            val minsX = startX + hrsW + colonSpace

            val dotR = clockPx * 0.048f
            val dotY1 = baselineY - rawCapH * 0.68f
            val dotY2 = baselineY - rawCapH * 0.42f

            // iPhone Rounded Lock Screen Clock
            if (!wet) {
                clockShadowPaint.setAlpha(if (isUncoveredBg) 70 else 46)
                canvas.drawText(hrs, startX, baselineY + 3.5f * u, clockShadowPaint)
                canvas.drawText(mins, minsX, baselineY + 3.5f * u, clockShadowPaint)
            }
            fillP.setAlpha(if (wet) 158 else 255)
            canvas.drawText(hrs, startX, baselineY, fillP)
            canvas.drawText(mins, minsX, baselineY, fillP)
            canvas.drawCircle(colonCx, dotY1, dotR, fillP)
            canvas.drawCircle(colonCx, dotY2, dotR, fillP)

            if (isUncoveredBg && !wet) {
                clockFrostPaint.setAlpha(120)
                canvas.drawText(hrs, startX, baselineY, clockFrostPaint)
                canvas.drawText(mins, minsX, baselineY, clockFrostPaint)
                canvas.drawCircle(colonCx, dotY1, dotR, clockFrostPaint)
                canvas.drawCircle(colonCx, dotY2, dotR, clockFrostPaint)
            }

            clockStrokePaint.setStrokeWidth(Math.max(1.5f, 1.5f * u))
            clockStrokePaint.setAlpha(if (wet) 65 else (if (isUncoveredBg) 155 else 165))
            canvas.drawText(hrs, startX, baselineY, clockStrokePaint)
            canvas.drawText(mins, minsX, baselineY, clockStrokePaint)
            canvas.drawCircle(colonCx, dotY1, dotR, clockStrokePaint)
            canvas.drawCircle(colonCx, dotY2, dotR, clockStrokePaint)

            canvas.restore()
        }

        /**
         * Clock digits rendered as the same Liquid Glass material used by the dock and the Continue
         * Watching / widget cards: blurred wallpaper body with an adaptive tint, a soft top glow, a
         * diagonal specular rim and a gentle drop shadow for separation.
         */
        private fun drawDockGlassClock(
            canvas: Canvas?,
            timeStr: String?,
            startX: Float,
            baselineY: Float,
            scaleY: Float,
            rawCapH: Float,
            clockPx: Float,
            u: Float,
            isDuo: Boolean,
            colonIdx: Int,
            fillP: TextPaint?,
        ) {
            val path = android.graphics.Path()
            if (isDuo && colonIdx >= 0) {
                val hrs = timeStr!!.substring(0, colonIdx)
                val mins = timeStr.substring(colonIdx + 1)
                val hrsW = fillP!!.measureText(hrs) * DUO_SCALE_X
                val colonSpace = 20f * u
                val colonCx = startX + hrsW + colonSpace * 0.5f
                val minsX = startX + hrsW + colonSpace
                appendDuoTextPath(fillP, hrs, startX, baselineY, scaleY, path)
                appendDuoTextPath(fillP, mins, minsX, baselineY, scaleY, path)
                val visualCapH = rawCapH * scaleY
                val dotR = visualCapH * 0.048f
                path.addCircle(
                    colonCx,
                    baselineY - visualCapH * 0.65f,
                    dotR,
                    android.graphics.Path.Direction.CW,
                )
                path.addCircle(
                    colonCx,
                    baselineY - visualCapH * 0.36f,
                    dotR,
                    android.graphics.Path.Direction.CW,
                )
            } else if (colonIdx >= 0) {
                val hrs = timeStr!!.substring(0, colonIdx)
                val mins = timeStr.substring(colonIdx + 1)
                val hrsW = fillP!!.measureText(hrs)
                val colonSpace = 24f * u
                val colonCx = startX + hrsW + colonSpace * 0.5f
                val minsX = startX + hrsW + colonSpace
                val tmp = android.graphics.Path()
                fillP.getTextPath(hrs, 0, hrs.length, startX, baselineY, tmp)
                path.addPath(tmp)
                tmp.reset()
                fillP.getTextPath(mins, 0, mins.length, minsX, baselineY, tmp)
                path.addPath(tmp)
                val dotR = clockPx * 0.048f
                path.addCircle(
                    colonCx,
                    baselineY - rawCapH * 0.68f,
                    dotR,
                    android.graphics.Path.Direction.CW,
                )
                path.addCircle(
                    colonCx,
                    baselineY - rawCapH * 0.42f,
                    dotR,
                    android.graphics.Path.Direction.CW,
                )
                if (scaleY != 1f) {
                    val sm = android.graphics.Matrix()
                    sm.setScale(1f, scaleY, startX, baselineY)
                    path.transform(sm)
                }
            } else {
                fillP!!.getTextPath(timeStr, 0, timeStr!!.length, startX, baselineY, path)
                if (scaleY != 1f) {
                    val sm = android.graphics.Matrix()
                    sm.setScale(1f, scaleY, startX, baselineY)
                    path.transform(sm)
                }
            }

            // 1. Soft drop shadow for separation from the wallpaper
            val shA = clockShadowPaint.getColor().ushr(24)
            clockShadowPaint.setAlpha(Math.max(24, shA))
            canvas!!.save()
            canvas.translate(0f, 3f * u)
            canvas.drawPath(path, clockShadowPaint)
            canvas.restore()

            // 2. Glass body: blurred wallpaper + adaptive tint (baked into the shader)
            fillP.setAlpha(255)
            canvas.drawPath(path, fillP)

            // 3. Top glow
            clockFrostPaint.setAlpha(255)
            canvas.drawPath(path, clockFrostPaint)

            // 4. Specular rim
            clockStrokePaint.setAlpha(255)
            canvas.drawPath(path, clockStrokePaint)
        }

        private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, viewW: Int, viewH: Int) {
            val bw = bmp.getWidth()
            val bh = bmp.getHeight()
            val scale = Math.max(viewW.toFloat() / bw, viewH.toFloat() / bh)
            val sw = viewW / scale
            val sh = viewH / scale
            val sx = Math.max(0, Math.round((bw - sw) * 0.5f))
            val sy = Math.max(0, Math.round((bh - sh) * 0.5f))
            srcRect.set(
                sx,
                sy,
                Math.min(bw, Math.round(sx + sw)),
                Math.min(bh, Math.round(sy + sh)),
            )
            dstRect.set(0f, 0f, viewW.toFloat(), viewH.toFloat())
            bmpPaint.setAlpha(255)
            canvas.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
        }

        companion object {

            private val SCENE_IO = Ui.newIdlePool(1, 20L, "scene-io")

            private fun bakeLoadedGlassFromBg(ls: LoadedScene, darkClock: Boolean) {
                if (ls.bg != null && !ls.bg!!.isRecycled()) {
                    val w = 480
                    val h = 270
                    val cropped = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val cropCv = Canvas(cropped)
                    val bw = ls.bg!!.getWidth()
                    val bh = ls.bg!!.getHeight()
                    val scale =
                        Math.max(w.toFloat() / Math.max(1, bw), h.toFloat() / Math.max(1, bh))
                    val sw = w / scale
                    val sh = h / scale
                    val sx = Math.max(0, Math.round((bw - sw) * 0.5f))
                    val sy = Math.max(0, Math.round((bh - sh) * 0.5f))
                    cropCv.drawBitmap(
                        ls.bg!!,
                        Rect(
                            sx,
                            sy,
                            Math.min(bw, Math.round(sx + sw)),
                            Math.min(bh, Math.round(sy + sh)),
                        ),
                        Rect(0, 0, w, h),
                        Paint(Paint.FILTER_BITMAP_FLAG),
                    )

                    // Sample average luminance of the clock region (upper-middle 10%..55%)
                    var sumLum = 0f
                    var count = 0
                    var py = h / 10
                    while (py < (h * 55) / 100) {
                        var px = w / 8
                        while (px < (w * 7) / 8) {
                            val c = cropped.getPixel(px, py)
                            val r = ((c shr 16) and 0xFF) / 255f
                            val g = ((c shr 8) and 0xFF) / 255f
                            val b = (c and 0xFF) / 255f
                            sumLum += (0.2126f * r + 0.7152f * g + 0.0722f * b)
                            count++
                            px += 8
                        }
                        py += 6
                    }
                    val avgLum = if (count > 0) (sumLum / count) else 0.35f

                    // Deep refractive blur so background colors blend smoothly into the clock
                    // digits
                    val smallBlur = Ui.blur(cropped, 160, 90, 8, 3)
                    val base =
                        Bitmap.createScaledBitmap(
                            if (smallBlur != null) smallBlur else cropped,
                            w,
                            h,
                            true,
                        )
                    if (smallBlur != null && smallBlur != base && smallBlur != cropped)
                        smallBlur.recycle()
                    cropped.recycle()

                    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val cv = Canvas(out)
                    val cm = ColorMatrix()
                    if (darkClock) {
                        cm.setSaturation(0.95f)
                        val sc =
                            ColorMatrix(
                                floatArrayOf(
                                    0.48f,
                                    0f,
                                    0f,
                                    0f,
                                    0f,
                                    0f,
                                    0.48f,
                                    0f,
                                    0f,
                                    0f,
                                    0f,
                                    0f,
                                    0.48f,
                                    0f,
                                    0f,
                                    0f,
                                    0f,
                                    0f,
                                    1f,
                                    0f,
                                )
                            )
                        cm.postConcat(sc)
                    } else {
                        // Dock / card Liquid Glass body: the blurred wallpaper itself with gentle
                        // saturation,
                        // then an adaptive tint exactly like MainActivity.LiquidGlass.tintFor():
                        // darker glass
                        // over bright artwork, light frost over dark artwork, so digits always
                        // stand out.
                        cm.setSaturation(1.6f)
                        // Same colour lift as Ui.glassBackdrop() used by the dock and cards
                        cm.postConcat(
                            ColorMatrix(
                                floatArrayOf(
                                    1.05f,
                                    0f,
                                    0f,
                                    0f,
                                    14f,
                                    0f,
                                    1.05f,
                                    0f,
                                    0f,
                                    14f,
                                    0f,
                                    0f,
                                    1.05f,
                                    0f,
                                    14f,
                                    0f,
                                    0f,
                                    0f,
                                    1f,
                                    0f,
                                )
                            )
                        )
                    }
                    val p = Paint(Paint.FILTER_BITMAP_FLAG)
                    p.setColorFilter(ColorMatrixColorFilter(cm))
                    cv.drawBitmap(base, 0f, 0f, p)
                    if (base != out) base.recycle()

                    if (!darkClock) {
                        // Exactly MainActivity.LiquidGlass.tintFor(): up to 36% black over bright
                        // art,
                        // a light white frost (max ~14%) over dark art.
                        val tint: Int
                        if (avgLum >= 0.45f) {
                            val a =
                                Math.round(
                                    0x1F + (Math.min(avgLum, 0.85f) - 0.45f) / 0.4f * (0x5C - 0x1F)
                                )
                            tint = Color.argb(a, 0, 0, 0)
                        } else {
                            val a = Math.round((0.45f - Math.max(avgLum, 0.05f)) / 0.4f * 0x24)
                            tint = Color.argb(a, 255, 255, 255)
                        }
                        cv.drawColor(tint)
                        ls.dockGlass = true
                        ls.clockLum = avgLum
                    } else {
                        // Luminous specular glass sheen while keeping background colors vivid
                        val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
                        val colors =
                            intArrayOf(
                                Color.argb(46, 255, 255, 255),
                                Color.argb(22, 255, 255, 255),
                                Color.argb(10, 255, 255, 255),
                                Color.argb(26, 255, 255, 255),
                            )
                        sheen.setShader(
                            LinearGradient(
                                0f,
                                0f,
                                w * 0.45f,
                                h.toFloat(),
                                colors,
                                floatArrayOf(0f, 0.35f, 0.65f, 1f),
                                Shader.TileMode.CLAMP,
                            )
                        )
                        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sheen)
                    }

                    ls.glassBaked = out
                    ls.glassShader =
                        BitmapShader(ls.glassBaked!!, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                }
            }

            private fun bakeGlassTexture(
                src: Bitmap?,
                darkClock: Boolean,
                wetBlur: Boolean,
            ): Bitmap? {
                val w = 480
                val h = 270
                val base = Ui.blur(src, w, h, if (wetBlur) 4 else 2, 2)
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val cv = Canvas(out)

                val cm = ColorMatrix()
                if (darkClock) {
                    // Fog scene: brightness(0.46) saturate(0.9)
                    cm.setSaturation(0.9f)
                    val scale =
                        ColorMatrix(
                            floatArrayOf(
                                0.46f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0.46f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0.46f,
                                0f,
                                0f,
                                0f,
                                0f,
                                0f,
                                1f,
                                0f,
                            )
                        )
                    cm.postConcat(scale)
                } else {
                    // Standard glass clock: brightness(1.08) saturate(1.25)
                    cm.setSaturation(1.25f)
                    val scale =
                        ColorMatrix(
                            floatArrayOf(
                                1.08f,
                                0f,
                                0f,
                                0f,
                                10f,
                                0f,
                                1.08f,
                                0f,
                                0f,
                                8f,
                                0f,
                                0f,
                                1.08f,
                                0f,
                                10f,
                                0f,
                                0f,
                                0f,
                                1f,
                                0f,
                            )
                        )
                    cm.postConcat(scale)
                }
                val p = Paint(Paint.FILTER_BITMAP_FLAG)
                p.setColorFilter(ColorMatrixColorFilter(cm))
                cv.drawBitmap(base!!, 0f, 0f, p)
                if (base != src) base.recycle()

                // Specular diagonal glass sheen (160deg)
                val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
                val colors =
                    if (darkClock)
                        intArrayOf(
                            Color.argb(65, 255, 255, 255),
                            Color.argb(28, 255, 255, 255),
                            Color.argb(10, 255, 255, 255),
                            Color.argb(25, 255, 255, 255),
                        )
                    else
                        intArrayOf(
                            Color.argb(68, 255, 255, 255),
                            Color.argb(28, 255, 255, 255),
                            Color.argb(10, 255, 255, 255),
                            Color.argb(26, 255, 255, 255),
                        )
                sheen.setShader(
                    LinearGradient(
                        0f,
                        0f,
                        w * 0.45f,
                        h.toFloat(),
                        colors,
                        floatArrayOf(0f, 0.35f, 0.65f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), sheen)
                return out
            }

            private fun buildGreeting(c: Context?): String? {
                val hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                val greet: String?
                if (hr >= 5 && hr < 12) {
                    greet = I18n.resourceString(c, R.string.text_good_morning)
                } else if (hr >= 12 && hr < 18) {
                    greet = I18n.resourceString(c, R.string.text_good_afternoon)
                } else if (hr >= 18 && hr < 22) {
                    greet = I18n.resourceString(c, R.string.text_good_evening)
                } else {
                    greet = I18n.resourceString(c, R.string.text_good_night)
                }
                try {
                    val cur = Profiles.current(c)
                    if (cur != null && cur.name != null) {
                        val name = I18n.profileName(c, cur.name).trim({ it <= ' ' })
                        if (!name.isEmpty()) {
                            return greet + ", " + name
                        }
                    }
                } catch (ignored: Exception) {}

                return greet
            }

            private val DUO_SCALE_X = 0.86f

            private fun formatTime(c: Context?): String {
                val pattern = if (isClock24h(c)) "HH:mm" else "h:mm"
                return SimpleDateFormat(pattern, Locale.US).format(Date())
            }
        }
    }
}
