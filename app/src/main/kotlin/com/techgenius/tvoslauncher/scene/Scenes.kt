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
import com.techgenius.tvoslauncher.ui.I18n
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

    internal val PREFIX_APP_DOCK_ROW = "dock_app_row_"

    // ─── Clock Color Presets ───────────────────────────────────────────────

    val CLOCK_COLOR_GLASS = "glass"
    val CLOCK_COLOR_WHITE = "white"
    val CLOCK_COLOR_GOLD = "gold"
    val CLOCK_COLOR_BLUE = "blue"
    val CLOCK_COLOR_MINT = "mint"
    val CLOCK_COLOR_ROSE = "rose"
    val CLOCK_COLOR_VIOLET = "violet"

    internal val CLOCK_COLORS =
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

}
