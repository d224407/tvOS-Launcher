package com.techgenius.tvoslauncher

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

    private val PREF_NAME = "custom_media"
    private val KEY_SCENE_WALL_TS = "scene_wall_ts"
    private val KEY_SCENE_FG_TS = "scene_fg_ts"
    private val KEY_CLASSIC_WALL_TS = "classic_wall_ts"
    private val KEY_MAX_RES_WALLPAPER = "max_res_wallpaper"

    @Volatile private var pendingPickedFile: File? = null
    @Volatile private var pendingPickedUri: Uri? = null

    private val ICON_CACHE = HashMap<String?, Bitmap?>()
    private val cachedSceneWalls = HashMap<Int?, Bitmap?>()
    private val cachedSceneWallTs = HashMap<Int?, Long?>()
    private val cachedSceneFgs = HashMap<Int?, Bitmap?>()
    private val cachedSceneFgTs = HashMap<Int?, Long?>()
    private val cachedClassicWalls = HashMap<Int?, Bitmap?>()
    private val cachedClassicWallTsMap = HashMap<Int?, Long?>()
    private var cachedClassicWall: Bitmap? = null
    private var cachedClassicWallTs = -1L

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

    private val redditBmpMap = HashMap<String?, Bitmap?>()
    private val redditLastFetchMap = HashMap<String?, Long?>()
    private val redditUrlDeckMap = HashMap<String?, List<String?>?>()
    private val redditDeckIdxMap = HashMap<String?, Int?>()
    private val redditLastUrlMap = HashMap<String?, String?>()
    private val redditFetchingMap = HashMap<String?, Boolean?>()

    private var pendingSystemPick: PendingSystemPick? = null

    val SCOPE_SCENE = "scene"
    val SCOPE_CLASSIC = "classic"
    val SCOPE_LOCK = "lock"

    private var cachedLockWall: Bitmap? = null
    private var cachedLockWallTs = -1L

    private val folderDeckMap = HashMap<String?, List<File?>?>()
    private val folderIndexMap = HashMap<String?, Int?>()
    private val folderPathCacheMap = HashMap<String?, String?>()
    private val folderCurrentBmpMap = HashMap<String?, Bitmap?>()
    private val folderCurrentFileMap = HashMap<String?, String?>()

    private val redditCallbacksMap = java.util.HashMap<String?, MutableList<Runnable?>?>()

    // ---------------------------------------------------------------- Settings Backup & Restore
    // (Download/tvos-launcher-settings.json)

    val SETTINGS_BACKUP_FILENAME = "tvos-launcher-settings.json"

    private val KNOWN_PREF_NAMES =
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

    private class PendingSystemPick(
        val activity: Activity?,
        val allowIco: Boolean,
        val maxW: Int,
        val maxH: Int,
        val callback: ImagePickedCallback?,
    )

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    // ---------------------------------------------------------------- Custom App Icons

    private fun safeKey(key: String?, pkg: String?): String {
        val raw =
            if ((pkg != null && !pkg.isEmpty())) pkg else (if (key != null) key else "unknown")
        return raw.replace(("[^a-zA-Z0-9._-]").toRegex(), "_")
    }

    private fun iconFile(c: Context, key: String?, pkg: String?): File {
        val dir = File(c.getFilesDir(), "custom_icons")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, safeKey(key, pkg) + ".png")
    }

    fun hasCustomAppIcon(c: Context?, key: String?, pkg: String?): Boolean {
        if (c == null) return false
        val f = iconFile(c, key, pkg)
        return f.exists() && f.length() > 0
    }

    fun getCustomAppIcon(c: Context?, key: String?, pkg: String?): Bitmap? {
        if (c == null) return null
        val sk = safeKey(key, pkg)
        synchronized(ICON_CACHE) {
            val cached = ICON_CACHE.get(sk)
            if (cached != null && !cached.isRecycled()) {
                return cached
            }
        }
        val f = iconFile(c, key, pkg)
        if (!f.exists() || f.length() == 0L) return null
        try {
            val b = BitmapFactory.decodeFile(f.getAbsolutePath())
            if (b != null) {
                synchronized(ICON_CACHE) { ICON_CACHE.put(sk, b) }
            }
            return b
        } catch (t: Throwable) {
            return null
        }
    }

    fun setCustomAppIcon(c: Context?, key: String?, pkg: String?, raw: Bitmap?): Boolean {
        if (c == null || raw == null) return false
        val sk = safeKey(key, pkg)
        val scaled =
            if (
                (raw.getWidth() == 512 &&
                    raw.getHeight() == 512 &&
                    ((raw.getPixel(0, 0).ushr(24)) == 255))
            )
                raw
            else prepareFullBleedAppIcon(raw, 512, 512)
        val f = iconFile(c, key, pkg)
        try {
            FileOutputStream(f)
                .use({ fos ->
                    scaled!!.compress(Bitmap.CompressFormat.PNG, 100, fos)
                    fos.flush()
                    synchronized(ICON_CACHE) { ICON_CACHE.put(sk, scaled) }
                    return true
                })
        } catch (t: Throwable) {
            return false
        }
    }

    /**
     * Renders an edited app icon with the user's chosen background color, zoom, and X/Y pan
     * offsets.
     */
    fun renderEditedAppIcon(
        trimmed: Bitmap,
        targetW: Int,
        targetH: Int,
        bgColor: Int,
        baseFillScale: Float,
        zoom: Float,
        offsetX: Float,
        offsetY: Float,
    ): Bitmap? {
        val sw = Math.max(1, trimmed.getWidth())
        val sh = Math.max(1, trimmed.getHeight())
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        cv.drawColor(bgColor or -0x1000000)

        val scale = baseFillScale * zoom
        val dw = sw * scale
        val dh = sh * scale
        val dx = (targetW - dw) * 0.5f + (offsetX * targetW)
        val dy = (targetH - dh) * 0.5f + (offsetY * targetH)
        cv.drawBitmap(trimmed, null, RectF(dx, dy, dx + dw, dy + dh), p)
        return out
    }

    /**
     * Interactive App Icon Editor shown after picking an image file:
     * - Live rounded-square preview icon updated on every change
     * - Background color picker (Auto + 13 colors)
     * - Zoom In / Zoom Out / Reset buttons
     * - Move Left / Right / Up / Down buttons
     * - Apply button to save and update the selected app icon
     */
    fun showAppIconEditor(
        activity: Activity?,
        appLabel: String?,
        rawBmp: Bitmap?,
        appFallbackColor: Int,
        onApply: ImagePickedCallback?,
    ) {
        if (activity == null || rawBmp == null || rawBmp.isRecycled()) return

        val trimmed = trimTransparentPadding(rawBmp)
        val sw = Math.max(1, trimmed!!.getWidth())
        val sh = Math.max(1, trimmed.getHeight())

        val cornerAlpha =
            Math.min(
                Math.min((trimmed.getPixel(0, 0).ushr(24)), (trimmed.getPixel(sw - 1, 0).ushr(24))),
                Math.min(
                    (trimmed.getPixel(0, sh - 1).ushr(24)),
                    (trimmed.getPixel(sw - 1, sh - 1).ushr(24)),
                ),
            )
        val midEdgeAlpha =
            Math.min(
                Math.min(
                    (trimmed.getPixel(sw / 2, 0).ushr(24)),
                    (trimmed.getPixel(sw / 2, sh - 1).ushr(24)),
                ),
                Math.min(
                    (trimmed.getPixel(0, sh / 2).ushr(24)),
                    (trimmed.getPixel(sw - 1, sh / 2).ushr(24)),
                ),
            )

        val sampledEdge = sampleDominantEdgeColor(trimmed)
        val autoColor =
            if (sampledEdge != 0) sampledEdge
            else (if (appFallbackColor != 0) (-0x1000000 or appFallbackColor) else -0xebeae7)

        val bgColors =
            intArrayOf(
                autoColor,
                -0xebeae7, // Dark
                -0x1000000, // Black
                -0x1, // White
                -0xc5c5c4, // Gray
                -0xc4d0, // Red
                -0x6b00, // Orange
                -0x3400, // Yellow
                -0xcb38a7, // Green
                -0xff3842, // Teal
                -0xff8501, // Blue
                -0xa7a92a, // Indigo
                -0x50ad22, // Purple
                -0xd2ab, // Pink
            )
        val bgNames =
            arrayOf<String?>(
                I18n.resourceString(activity, R.string.text_auto),
                I18n.resourceString(activity, R.string.text_dark),
                I18n.resourceString(activity, R.string.text_black),
                I18n.resourceString(activity, R.string.text_white),
                I18n.resourceString(activity, R.string.text_gray),
                I18n.resourceString(activity, R.string.text_red),
                I18n.resourceString(activity, R.string.text_orange),
                I18n.resourceString(activity, R.string.text_yellow),
                I18n.resourceString(activity, R.string.text_green),
                I18n.resourceString(activity, R.string.text_teal),
                I18n.resourceString(activity, R.string.text_blue),
                I18n.resourceString(activity, R.string.text_indigo),
                I18n.resourceString(activity, R.string.text_purple),
                I18n.resourceString(activity, R.string.text_pink),
            )

        val bleedBoost = if ((cornerAlpha < 180 && midEdgeAlpha >= 200)) 1.06f else 1.0f
        val bgIdx = intArrayOf(0)
        val zoom = floatArrayOf(1.0f)
        val offX = floatArrayOf(0.0f)
        val offY = floatArrayOf(0.0f)

        val screenW = activity.getResources()!!.getDisplayMetrics()!!.widthPixels
        val screenH = activity.getResources()!!.getDisplayMetrics()!!.heightPixels
        val u = Math.min(screenW / 960f, screenH / 540f)

        val root = LinearLayout(activity)
        root.setOrientation(LinearLayout.VERTICAL)
        val padH = Math.round(22 * u)
        val padV = Math.round(18 * u)
        root.setPaddingRelative(padH, padV, padH, padV)
        val cardBg = GradientDrawable()
        cardBg.setCornerRadius(20 * u)
        cardBg.setColor(-0xe3e3de)
        cardBg.setStroke(Math.max(1, Math.round(1.2f * u)), 0x26FFFFFF)
        root.setBackground(cardBg)

        // Title
        val titleView = TextView(activity)
        titleView.setText(
            (I18n.resourceString(activity, R.string.text_app_icon_editor) +
                (if (appLabel != null && !appLabel.isEmpty()) " — " + appLabel else ""))
        )
        titleView.setTextColor(Color.WHITE)
        titleView.setTypeface(Ui.font(activity, "semibold"))
        Ui.textSize(titleView, 16f)
        val tlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        tlp.bottomMargin = Math.round(14 * u)
        root.addView(titleView, tlp)

        // 2-Column Body: Left = Live Preview Icon, Right = Controls
        val body = LinearLayout(activity)
        body.setOrientation(LinearLayout.HORIZONTAL)
        body.setGravity(Gravity.CENTER_VERTICAL)

        // Left Column: Preview Box
        val leftCol = LinearLayout(activity)
        leftCol.setOrientation(LinearLayout.VERTICAL)
        leftCol.setGravity(Gravity.CENTER_HORIZONTAL)
        val leftLp =
            LinearLayout.LayoutParams(Math.round(154 * u), ViewGroup.LayoutParams.WRAP_CONTENT)
        leftLp.setMarginEnd(Math.round(20 * u))

        val prevSize = Math.round(112 * u)
        val prevRad = 24f * u
        val previewFrame = FrameLayout(activity)
        val framePad = Math.round(4 * u)
        previewFrame.setPaddingRelative(framePad, framePad, framePad, framePad)
        val frameBg = GradientDrawable()
        frameBg.setCornerRadius(prevRad + framePad)
        frameBg.setColor(0x18FFFFFF)
        frameBg.setStroke(Math.max(1, Math.round(1.5f * u)), 0x44FFFFFF)
        previewFrame.setBackground(frameBg)

        val previewIv = ImageView(activity)
        previewIv.setScaleType(ImageView.ScaleType.FIT_XY)
        previewIv.setOutlineProvider(
            object : ViewOutlineProvider() {
                public override fun getOutline(v: View?, o: Outline?) {
                    o!!.setRoundRect(0, 0, v!!.getWidth(), v.getHeight(), prevRad)
                }
            }
        )
        previewIv.setClipToOutline(true)
        previewFrame.addView(previewIv, FrameLayout.LayoutParams(prevSize, prevSize))
        leftCol.addView(
            previewFrame,
            LinearLayout.LayoutParams(prevSize + framePad * 2, prevSize + framePad * 2),
        )

        val previewCap = TextView(activity)
        previewCap.setText(I18n.resourceString(activity, R.string.text_preview))
        previewCap.setTextColor(-0x33000001)
        previewCap.setTypeface(Ui.font(activity, "medium"))
        Ui.textSize(previewCap, 11.5f)
        previewCap.setGravity(Gravity.CENTER)
        val capLp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        capLp.topMargin = Math.round(8 * u)
        leftCol.addView(previewCap, capLp)

        val statusText = TextView(activity)
        statusText.setTextColor(-0x66000001)
        statusText.setTypeface(Ui.font(activity, "regular"))
        Ui.textSize(statusText, 10.5f)
        statusText.setGravity(Gravity.CENTER)
        val stLp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        stLp.topMargin = Math.round(2 * u)
        leftCol.addView(statusText, stLp)

        body.addView(leftCol, leftLp)

        // Right Column: Controls
        val rightCol = LinearLayout(activity)
        rightCol.setOrientation(LinearLayout.VERTICAL)
        val rightLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

        // Swatch dot & Color label in Background Color row
        val colorDot = View(activity)
        val dotBg = GradientDrawable()
        dotBg.setShape(GradientDrawable.OVAL)
        dotBg.setStroke(Math.max(1, Math.round(1.2f * u)), -0x77000001)
        colorDot.setBackground(dotBg)
        val colorValueTv = TextView(activity)
        colorValueTv.setTextColor(Color.WHITE)
        colorValueTv.setTypeface(Ui.font(activity, "semibold"))
        Ui.textSize(colorValueTv, 12.5f)

        val updatePreview = Runnable {
            val previewPx = 256
            val baseScale256 =
                Math.max(previewPx / sw.toFloat(), previewPx / sh.toFloat()) * bleedBoost
            val bmp =
                renderEditedAppIcon(
                    trimmed,
                    previewPx,
                    previewPx,
                    bgColors[bgIdx[0]],
                    baseScale256,
                    zoom[0],
                    offX[0],
                    offY[0],
                )
            previewIv.setImageBitmap(bmp)
            dotBg.setColor(bgColors[bgIdx[0]] or -0x1000000)
            colorValueTv.setText(bgNames[bgIdx[0]])
            val zPct = Math.round(zoom[0] * 100f)
            val xPct = Math.round(offX[0] * 100f)
            val yPct = Math.round(offY[0] * 100f)
            statusText.setText(
                (zPct.toString() +
                    "%  ·  X:" +
                    (if (xPct >= 0) "+" + xPct else xPct) +
                    "  Y:" +
                    (if (yPct >= 0) "+" + yPct else yPct))
            )
        }

        // 1. Background Color Row
        val bgRow =
            createEditorControlRow(
                activity,
                rightCol,
                u,
                I18n.resourceString(activity, R.string.text_background_color),
            )
        val prevColorBtn =
            createEditorButton(
                activity,
                u,
                "◀",
                {
                    bgIdx[0] = (bgIdx[0] - 1 + bgColors.size) % bgColors.size
                    updatePreview.run()
                },
            )
        val colorBadge = LinearLayout(activity)
        colorBadge.setOrientation(LinearLayout.HORIZONTAL)
        colorBadge.setGravity(Gravity.CENTER_VERTICAL)
        colorBadge.setPaddingRelative(
            Math.round(10 * u),
            Math.round(5 * u),
            Math.round(10 * u),
            Math.round(5 * u),
        )
        val dotSz = Math.round(14 * u)
        val dlp = LinearLayout.LayoutParams(dotSz, dotSz)
        dlp.setMarginEnd(Math.round(7 * u))
        colorBadge.addView(colorDot, dlp)
        colorBadge.addView(colorValueTv)
        val nextColorBtn =
            createEditorButton(
                activity,
                u,
                "▶",
                {
                    bgIdx[0] = (bgIdx[0] + 1) % bgColors.size
                    updatePreview.run()
                },
            )
        bgRow.addView(prevColorBtn)
        bgRow.addView(colorBadge)
        bgRow.addView(nextColorBtn)

        // 2. Zoom Row
        val zoomRow =
            createEditorControlRow(
                activity,
                rightCol,
                u,
                I18n.resourceString(activity, R.string.text_zoom),
            )
        val zoomOutBtn =
            createEditorButton(
                activity,
                u,
                "－ " + I18n.resourceString(activity, R.string.text_zoom_out),
                {
                    zoom[0] = Math.max(0.25f, Math.round((zoom[0] - 0.08f) * 100f) / 100f)
                    updatePreview.run()
                },
            )
        val zoomInBtn =
            createEditorButton(
                activity,
                u,
                "＋ " + I18n.resourceString(activity, R.string.text_zoom_in),
                {
                    zoom[0] = Math.min(3.00f, Math.round((zoom[0] + 0.08f) * 100f) / 100f)
                    updatePreview.run()
                },
            )
        val resetBtn =
            createEditorButton(
                activity,
                u,
                "↺ " + I18n.resourceString(activity, R.string.text_reset_a1f27d),
                {
                    zoom[0] = 1.0f
                    offX[0] = 0.0f
                    offY[0] = 0.0f
                    bgIdx[0] = 0
                    updatePreview.run()
                },
            )
        zoomRow.addView(zoomOutBtn)
        zoomRow.addView(zoomInBtn)
        zoomRow.addView(resetBtn)

        // 3. Move (Left / Right / Up / Down) Row
        val moveRow =
            createEditorControlRow(
                activity,
                rightCol,
                u,
                I18n.resourceString(activity, R.string.text_move_icon),
            )
        val moveLeftBtn =
            createEditorButton(
                activity,
                u,
                "← " + I18n.resourceString(activity, R.string.text_left),
                {
                    offX[0] = Math.max(-0.80f, Math.round((offX[0] - 0.04f) * 100f) / 100f)
                    updatePreview.run()
                },
            )
        val moveRightBtn =
            createEditorButton(
                activity,
                u,
                "→ " + I18n.resourceString(activity, R.string.text_right),
                {
                    offX[0] = Math.min(0.80f, Math.round((offX[0] + 0.04f) * 100f) / 100f)
                    updatePreview.run()
                },
            )
        val moveUpBtn =
            createEditorButton(
                activity,
                u,
                "↑ " + I18n.resourceString(activity, R.string.text_up),
                {
                    offY[0] = Math.max(-0.80f, Math.round((offY[0] - 0.04f) * 100f) / 100f)
                    updatePreview.run()
                },
            )
        val moveDownBtn =
            createEditorButton(
                activity,
                u,
                "↓ " + I18n.resourceString(activity, R.string.text_down),
                {
                    offY[0] = Math.min(0.80f, Math.round((offY[0] + 0.04f) * 100f) / 100f)
                    updatePreview.run()
                },
            )
        moveRow.addView(moveLeftBtn)
        moveRow.addView(moveRightBtn)
        moveRow.addView(moveUpBtn)
        moveRow.addView(moveDownBtn)

        body.addView(rightCol, rightLp)
        root.addView(
            body,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Bottom Action Buttons: Cancel & Apply
        val actionRow = LinearLayout(activity)
        actionRow.setOrientation(LinearLayout.HORIZONTAL)
        actionRow.setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
        val actLp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        actLp.topMargin = Math.round(16 * u)

        val dlg =
            AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setView(root)!!
                .create()

        val cancelBtn =
            createEditorButton(
                activity,
                u,
                I18n.resourceString(activity, R.string.text_cancel),
                Runnable({ dlg!!.dismiss() }),
            )
        val applyBtn =
            createEditorButton(
                activity,
                u,
                "✓  " + I18n.resourceString(activity, R.string.text_apply),
                {
                    val outPx = 512
                    val baseScale512 =
                        Math.max(outPx / sw.toFloat(), outPx / sh.toFloat()) * bleedBoost
                    val finalBmp =
                        renderEditedAppIcon(
                            trimmed,
                            outPx,
                            outPx,
                            bgColors[bgIdx[0]],
                            baseScale512,
                            zoom[0],
                            offX[0],
                            offY[0],
                        )
                    dlg!!.dismiss()
                    if (onApply != null) {
                        onApply.onImagePicked(finalBmp)
                    }
                },
            )
        actionRow.addView(cancelBtn)
        actionRow.addView(applyBtn)
        root.addView(actionRow, actLp)

        updatePreview.run()
        dlg!!.show()
        if (dlg.getWindow() != null) {
            dlg.getWindow()!!.setBackgroundDrawableResource(android.R.color.transparent)
            dlg.getWindow()!!.setLayout(Math.round(580 * u), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        applyBtn.requestFocus()
    }

    private fun createEditorControlRow(
        activity: Activity?,
        parent: LinearLayout,
        u: Float,
        label: String?,
    ): LinearLayout {
        val container = LinearLayout(activity)
        container.setOrientation(LinearLayout.VERTICAL)
        val clp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        clp.bottomMargin = Math.round(10 * u)

        val lbl = TextView(activity)
        lbl.setText(label)
        lbl.setTextColor(-0x66000001)
        lbl.setTypeface(Ui.font(activity, "medium"))
        Ui.textSize(lbl, 11f)
        val llp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        llp.bottomMargin = Math.round(4 * u)
        container.addView(lbl, llp)

        val buttons = LinearLayout(activity)
        buttons.setOrientation(LinearLayout.HORIZONTAL)
        buttons.setGravity(Gravity.CENTER_VERTICAL)
        container.addView(
            buttons,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        parent.addView(container, clp)
        return buttons
    }

    private fun createEditorButton(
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

    /**
     * Trims transparent padding/drop-shadow margins around PNG/ICO app icons and scales the icon to
     * completely fill the target dimensions so custom PNG icons match the full app icon size.
     */
    fun prepareFullBleedAppIcon(raw: Bitmap?, targetW: Int, targetH: Int): Bitmap? {
        if (raw == null || raw.isRecycled()) return raw
        val trimmed = trimTransparentPadding(raw)
        val sw = Math.max(1, trimmed!!.getWidth())
        val sh = Math.max(1, trimmed.getHeight())

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Check if trimmed icon is a rounded-square/squircle with transparent corners
        val cornerAlpha =
            Math.min(
                Math.min((trimmed.getPixel(0, 0).ushr(24)), (trimmed.getPixel(sw - 1, 0).ushr(24))),
                Math.min(
                    (trimmed.getPixel(0, sh - 1).ushr(24)),
                    (trimmed.getPixel(sw - 1, sh - 1).ushr(24)),
                ),
            )
        val midEdgeAlpha =
            Math.min(
                Math.min(
                    (trimmed.getPixel(sw / 2, 0).ushr(24)),
                    (trimmed.getPixel(sw / 2, sh - 1).ushr(24)),
                ),
                Math.min(
                    (trimmed.getPixel(0, sh / 2).ushr(24)),
                    (trimmed.getPixel(sw - 1, sh / 2).ushr(24)),
                ),
            )

        // Sample dominant edge color to fill behind any transparent pixels
        val bgColor = sampleDominantEdgeColor(trimmed)
        if (bgColor != 0) {
            cv.drawColor(bgColor)
        }

        // Scale to fill targetW x targetH completely; if the PNG has rounded transparent corners
        // while mid-edges are opaque, add a slight zoom (1.06x) so rounded corners bleed cleanly
        var baseScale = Math.max(targetW / sw.toFloat(), targetH / sh.toFloat())
        if (cornerAlpha < 180 && midEdgeAlpha >= 200) {
            baseScale *= 1.06f
        }
        val dw = sw * baseScale
        val dh = sh * baseScale
        val dx = (targetW - dw) * 0.5f
        val dy = (targetH - dh) * 0.5f
        cv.drawBitmap(trimmed, null, RectF(dx, dy, dx + dw, dy + dh), p)
        return out
    }

    /**
     * Crops away transparent outer padding (and soft drop-shadow fringes on PNG icons) so the
     * actual icon artwork fills the bounding box edge-to-edge.
     */
    fun trimTransparentPadding(src: Bitmap?): Bitmap? {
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

    private fun findAlphaBounds(pixels: IntArray?, w: Int, h: Int, minAlpha: Int): IntArray? {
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

    private fun sampleDominantEdgeColor(bmp: Bitmap): Int {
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

    fun clearCustomAppIcon(c: Context?, key: String?, pkg: String?) {
        if (c == null) return
        val sk = safeKey(key, pkg)
        synchronized(ICON_CACHE) { ICON_CACHE.remove(sk) }
        val f = iconFile(c, key, pkg)
        if (f.exists()) f.delete()
    }

    /** Creates a 360x216 banner Bitmap for Classic mode from a custom app icon bitmap. */
    fun buildClassicBannerFromCustomIcon(rawIcon: Bitmap?, fallbackColor: Int): Bitmap? {
        val icon = trimTransparentPadding(rawIcon)
        val w = 360
        val h = 216
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // Scale to fill the entire 360x216 icon area edge-to-edge
        val bgColor = sampleDominantEdgeColor(icon!!)
        canvas.drawColor(
            if (bgColor != 0) bgColor else (if (fallbackColor != 0) fallbackColor else -0xe3e3e2)
        )
        val scale =
            Math.max(
                w / Math.max(1, icon.getWidth()).toFloat(),
                h / Math.max(1, icon.getHeight()).toFloat(),
            )
        val sw = icon.getWidth() * scale
        val sh = icon.getHeight() * scale
        val dx = (w - sw) * 0.5f
        val dy = (h - sh) * 0.5f
        canvas.drawBitmap(icon, null, RectF(dx, dy, dx + sw, dy + sh), p)
        return out
    }

    // ---------------------------------------------------------------- Custom Wallpapers (Unlimited
    // Slots + 3 Modes)

    fun isMaxResolutionWallpaperEnabled(c: Context?): Boolean {
        return c != null && prefs(c)!!.getBoolean(KEY_MAX_RES_WALLPAPER, false)
    }

    fun setMaxResolutionWallpaperEnabled(c: Context?, enabled: Boolean) {
        if (c == null) return
        prefs(c)!!.edit()!!.putBoolean(KEY_MAX_RES_WALLPAPER, enabled)!!.apply()
        clearAllWallpaperCaches()
    }

    fun getWallpaperQualityLabel(c: Context?): String? {
        return I18n.resourceString(
            c,
            if (isMaxResolutionWallpaperEnabled(c)) R.string.text_wallpaper_quality_max
            else R.string.text_wallpaper_quality_compressed,
        )
    }

    fun getPreferredWallpaperBounds(c: Context?): IntArray {
        if (!isMaxResolutionWallpaperEnabled(c) || c == null) {
            return intArrayOf(1920, 1080)
        }
        val p = Ui.screen(c)
        val w = Math.min(4096, Math.max(3840, p.x))
        val h = Math.min(4096, Math.max(2160, p.y))
        return intArrayOf(w, h)
    }

    fun clearAllWallpaperCaches() {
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

    private fun savePickedOriginalIfPresent(c: Context?, dest: File?) {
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
    private fun copyStream(`is`: InputStream, fos: FileOutputStream?, maxBytes: Int) {
        val buf = ByteArray(16384)
        var total = 0
        var r: Int
        while (`is`.read(buf).also { r = it } > 0) {
            total += r
            if (total > maxBytes) throw IllegalStateException("File exceeds limit")
            fos!!.write(buf, 0, r)
        }
    }

    fun isCustomWallpaperEnabled(c: Context?, scope: String?): Boolean {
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

    fun setCustomWallpaperEnabled(c: Context?, scope: String?, enabled: Boolean) {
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

    fun getCustomWallpaperSubMode(c: Context?, scope: String?): Int {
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

    fun setCustomWallpaperSubMode(c: Context?, scope: String?, mode: Int) {
        if (c == null || scope == null) return
        val m = Math.max(0, Math.min(2, mode))
        prefs(c)!!.edit()!!.putInt("custom_wall_submode_" + scope, m)!!.apply()
        if (isCustomWallpaperEnabled(c, scope)) {
            setCustomWallpaperEnabled(c, scope, true)
        }
    }

    fun getCustomWallpaperModeLabel(c: Context?, scope: String?): String? {
        val m = getCustomWallpaperSubMode(c, scope)
        if (m == CUSTOM_MODE_FOLDER_SHUFFLE) {
            return I18n.resourceString(c, R.string.text_shuffle_folder_dc8ec3)
        } else if (m == CUSTOM_MODE_REDDIT) {
            return I18n.resourceString(c, R.string.text_reddit_wallpapers)
        }
        return I18n.resourceString(c, R.string.text_single_multi_wallpapers)
    }

    fun getActiveCustomSlot(c: Context?, scope: String?): Int {
        if (c == null || scope == null) return 1
        return Math.max(1, prefs(c)!!.getInt("custom_active_slot_" + scope, 1))
    }

    fun setActiveCustomSlot(c: Context?, scope: String?, slot: Int) {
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

    fun getCustomSlotCount(c: Context?, scope: String?): Int {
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

    private fun sceneWallFile(c: Context, slot: Int): File {
        val s = Math.max(1, slot)
        val name =
            if ((s == 1)) "custom_scene_wallpaper.jpg" else ("custom_scene_wallpaper_" + s + ".jpg")
        return File(c.getFilesDir(), name)
    }

    private fun sceneWallOrigFile(c: Context, slot: Int): File {
        val s = Math.max(1, slot)
        val name =
            if ((s == 1)) "custom_scene_wallpaper_orig.img"
            else ("custom_scene_wallpaper_orig_" + s + ".img")
        return File(c.getFilesDir(), name)
    }

    private fun sceneWallTsKey(slot: Int): String {
        val s = Math.max(1, slot)
        return if ((s == 1)) KEY_SCENE_WALL_TS else (KEY_SCENE_WALL_TS + "_" + s)
    }

    private fun sceneFgFile(c: Context, slot: Int): File {
        val s = Math.max(1, slot)
        val name = if ((s == 1)) "custom_scene_fg.png" else ("custom_scene_fg_" + s + ".png")
        return File(c.getFilesDir(), name)
    }

    private fun sceneFgTsKey(slot: Int): String {
        val s = Math.max(1, slot)
        return if ((s == 1)) KEY_SCENE_FG_TS else (KEY_SCENE_FG_TS + "_" + s)
    }

    private fun classicWallFile(c: Context, slot: Int = 1): File {
        val s = Math.max(1, slot)
        val name =
            if ((s == 1)) "custom_classic_wallpaper.jpg"
            else ("custom_classic_wallpaper_" + s + ".jpg")
        return File(c.getFilesDir(), name)
    }

    private fun classicWallOrigFile(c: Context, slot: Int): File {
        val s = Math.max(1, slot)
        val name =
            if ((s == 1)) "custom_classic_wallpaper_orig.img"
            else ("custom_classic_wallpaper_orig_" + s + ".img")
        return File(c.getFilesDir(), name)
    }

    private fun classicWallTsKey(slot: Int): String {
        val s = Math.max(1, slot)
        return if ((s == 1)) KEY_CLASSIC_WALL_TS else (KEY_CLASSIC_WALL_TS + "_" + s)
    }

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

    fun setCustomSceneWallpaper(c: Context?, raw: Bitmap?): Boolean {
        return setCustomSceneWallpaper(c, 1, raw)
    }

    fun setCustomSceneWallpaper(c: Context?, slot: Int, raw: Bitmap?): Boolean {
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

    fun addCustomWallpaperSlot(c: Context?, scope: String?, raw: Bitmap?): Int {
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

    fun removeCustomWallpaperSlot(c: Context?, scope: String?, slot: Int) {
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

    fun getCustomSceneWallpaper(c: Context?, reqW: Int, reqH: Int): Bitmap? {
        return getCustomSceneWallpaper(c, 1, reqW, reqH)
    }

    fun getCustomSceneWallpaper(c: Context?, slot: Int, reqW: Int, reqH: Int): Bitmap? {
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

    fun hasCustomSceneForeground(c: Context?, slot: Int): Boolean {
        if (c == null) return false
        val f = sceneFgFile(c, slot)
        return f.exists() && f.length() > 0
    }

    fun getCustomSceneForegroundTimestamp(c: Context?, slot: Int): Long {
        return prefs(c!!)!!.getLong(sceneFgTsKey(slot), 0L)
    }

    fun setCustomSceneForeground(c: Context?, slot: Int, raw: Bitmap?): Boolean {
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

    fun clearCustomSceneForeground(c: Context?, slot: Int) {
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

    fun getCustomSceneForeground(c: Context?, slot: Int, reqW: Int, reqH: Int): Bitmap? {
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

    @JvmOverloads
    fun hasCustomClassicWallpaper(
        c: Context?,
        slot: Int = getActiveCustomSlot(c, SCOPE_CLASSIC),
    ): Boolean {
        if (c == null) return false
        val f = classicWallFile(c, slot)
        return f.exists() && f.length() > 0
    }

    fun setCustomClassicWallpaper(c: Context?, raw: Bitmap?): Boolean {
        return setCustomClassicWallpaper(c, getActiveCustomSlot(c, SCOPE_CLASSIC), raw)
    }

    fun setCustomClassicWallpaper(c: Context?, slot: Int, raw: Bitmap?): Boolean {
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

    // ---------------------------------------------------------------- Lock Screen Custom Wallpaper
    // & Folder Shuffle

    private fun lockWallFile(c: Context): File {
        val dir = File(c.getFilesDir(), "custom_wallpapers")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "lock_wallpaper.jpg")
    }

    private fun lockWallOrigFile(c: Context): File {
        val dir = File(c.getFilesDir(), "custom_wallpapers")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "lock_wallpaper_orig.img")
    }

    fun hasCustomLockWallpaper(c: Context?): Boolean {
        if (c == null) return false
        val f = lockWallFile(c)
        return f.exists() && f.length() > 0
    }

    fun setCustomLockWallpaper(c: Context?, raw: Bitmap?): Boolean {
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

    fun getCustomLockTimestamp(c: Context?): Long {
        if (c == null) return 0L
        return prefs(c)!!.getLong("lock_wall_ts", 0L)
    }

    fun getCustomLockWallpaper(c: Context?, reqW: Int, reqH: Int): Bitmap? {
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

    fun getCustomLockWallpaper(c: Context?): Bitmap? {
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

    fun setWallpaperShuffleFolder(c: Context?, scope: String?, folderPath: String?) {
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

    fun getWallpaperShuffleFolder(c: Context?, scope: String?): String {
        if (c == null || scope == null) return ""
        val p = prefs(c)!!.getString("shuffle_folder_" + scope, "")
        return if (p != null) p else ""
    }

    fun hasWallpaperShuffleFolder(c: Context?, scope: String?): Boolean {
        val path = getWallpaperShuffleFolder(c, scope)
        if (path.isEmpty()) return false
        val dir = File(path)
        return dir.exists() && dir.isDirectory() && countImagesInFolder(dir) > 0
    }

    fun countImagesInFolder(dir: File?): Int {
        return listFolderImages(dir).size
    }

    fun isFolderImageDisabled(c: Context?, scope: String?, absPath: String?): Boolean {
        if (c == null || scope == null || absPath == null) return false
        val set = prefs(c)!!.getStringSet("disabled_folder_imgs_" + scope, null)
        return set != null && set.contains(absPath)
    }

    fun setFolderImageDisabled(c: Context?, scope: String?, absPath: String?, disabled: Boolean) {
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

    fun listEnabledFolderImages(c: Context?, scope: String?, dir: File?): List<File?> {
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

    fun listFolderImages(dir: File?): List<File?> {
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

    fun getWallpaperShuffleFolderSummary(c: Context?, scope: String?): String? {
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

    fun getNextShuffledFolderBitmap(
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

    // ---------------------------------------------------------------- Reddit Wallpapers Engine

    fun getRedditSubreddits(c: Context?, scope: String?): MutableSet<String?> {
        if (c == null || scope == null) return mutableSetOf<String?>("wallpapers")
        val raw = prefs(c)!!.getStringSet("reddit_subs_" + scope, null)
        if (raw == null || raw.isEmpty()) {
            val def = java.util.HashSet<String?>()
            def.add("wallpapers")
            def.add("EarthPorn")
            return def
        }
        return java.util.HashSet<String?>(raw)
    }

    fun getAllKnownRedditSubreddits(c: Context?, scope: String?): List<String?> {
        val out = ArrayList<String?>(Arrays.asList<String?>(*DEFAULT_REDDIT_SUBS))
        val selected = getRedditSubreddits(c, scope)
        for (s in selected) {
            var exists = false
            for (d in out) {
                if (d!!.equals(s!!, ignoreCase = true)) {
                    exists = true
                    break
                }
            }
            if (!exists) out.add(s)
        }
        return out
    }

    private fun invalidateRedditDeckAndCache(c: Context?, scope: String?) {
        if (c != null && scope != null) {
            prefs(c)!!.edit()!!.putLong("reddit_wall_ts_" + scope, 0L)!!.apply()
        }
        synchronized(redditUrlDeckMap) {
            redditUrlDeckMap.remove(scope)
            redditDeckIdxMap.remove(scope)
            redditLastUrlMap.remove(scope)
        }
        synchronized(redditBmpMap) {
            redditBmpMap.remove(scope)
            redditLastFetchMap.remove(scope)
        }
    }

    fun toggleRedditSubreddit(c: Context?, scope: String?, sub: String?) {
        if (c == null || scope == null || sub == null) return
        val clean = sub.trim({ it <= ' ' }).replaceFirst(("^/?r/").toRegex(), "")
        if (clean.isEmpty()) return
        val cur = getRedditSubreddits(c, scope)
        var match: String? = null
        for (s in cur) {
            if (s!!.equals(clean, ignoreCase = true)) {
                match = s
                break
            }
        }
        if (match != null) {
            if (cur.size > 1) cur.remove(match)
        } else {
            cur.add(clean)
        }
        prefs(c)!!.edit()!!.putStringSet("reddit_subs_" + scope, cur)!!.apply()
        invalidateRedditDeckAndCache(c, scope)
    }

    fun addCustomRedditSubreddit(c: Context?, scope: String?, sub: String?) {
        if (c == null || scope == null || sub == null) return
        val clean =
            sub.trim({ it <= ' ' })
                .replaceFirst(("^/?r/").toRegex(), "")
                .replace(("[^a-zA-Z0-9_]").toRegex(), "")
        if (clean.isEmpty()) return
        val cur = getRedditSubreddits(c, scope)
        cur.add(clean)
        prefs(c)!!.edit()!!.putStringSet("reddit_subs_" + scope, cur)!!.apply()
        invalidateRedditDeckAndCache(c, scope)
    }

    fun getRedditSubredditsSummary(c: Context?, scope: String?): String {
        val subs = getRedditSubreddits(c, scope)
        val sb = StringBuilder()
        var i = 0
        for (s in subs) {
            if (i > 0) sb.append(", ")
            sb.append("r/").append(s)
            i++
            if (i >= 3 && subs.size > 3) {
                sb.append(" +").append(subs.size - 3)
                break
            }
        }
        return sb.toString()
    }

    fun getRedditIntervalMinutes(c: Context?, scope: String?): Int {
        if (c == null || scope == null) return 15
        return prefs(c)!!.getInt("reddit_interval_min_" + scope, 15)
    }

    fun setRedditIntervalMinutes(c: Context?, scope: String?, mins: Int) {
        if (c == null || scope == null) return
        prefs(c)!!.edit()!!.putInt("reddit_interval_min_" + scope, mins)!!.apply()
    }

    fun cycleRedditIntervalMinutes(c: Context?, scope: String?) {
        val cur = getRedditIntervalMinutes(c, scope)
        var next = REDDIT_INTERVAL_MINS[0]
        for (i in REDDIT_INTERVAL_MINS.indices) {
            if (REDDIT_INTERVAL_MINS[i] == cur) {
                next = REDDIT_INTERVAL_MINS[(i + 1) % REDDIT_INTERVAL_MINS.size]
                break
            }
        }
        setRedditIntervalMinutes(c, scope, next)
    }

    fun getRedditIntervalLabel(c: Context?, scope: String?): String {
        val mins = getRedditIntervalMinutes(c, scope)
        if (mins >= 60 && mins % 60 == 0) {
            val hrs = mins / 60
            return hrs.toString() +
                " " +
                I18n.resourceString(
                    c,
                    if (hrs == 1) R.string.unit_hour_one else R.string.unit_hour_other,
                )
        }
        return mins.toString() +
            " " +
            I18n.resourceString(
                c,
                if (mins == 1) R.string.unit_minute_one else R.string.unit_minute_other,
            )
    }

    fun isRedditChangeDue(c: Context?, scope: String?): Boolean {
        if (c == null || scope == null) return false
        val last = prefs(c)!!.getLong("reddit_wall_ts_" + scope, 0L)
        val intervalMs = Math.max(1, getRedditIntervalMinutes(c, scope)) * 60_000L
        return (System.currentTimeMillis() - last) >= intervalMs
    }

    fun getRedditWallpaperTimestamp(c: Context?, scope: String?): Long {
        if (c == null || scope == null) return 0L
        return prefs(c)!!.getLong("reddit_wall_ts_" + scope, 0L)
    }

    private fun redditCacheFile(c: Context, scope: String?): File {
        val dir = File(c.getFilesDir(), "reddit_wallpapers")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "reddit_wall_" + scope + ".jpg")
    }

    private fun redditOrigCacheFile(c: Context, scope: String?): File {
        val dir = File(c.getFilesDir(), "reddit_wallpapers")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "reddit_wall_" + scope + "_orig.img")
    }

    fun getRedditWallpaperBitmap(c: Context?, scope: String?, reqW: Int, reqH: Int): Bitmap? {
        if (c == null || scope == null) return null
        val now = System.currentTimeMillis()
        val intervalMin = getRedditIntervalMinutes(c, scope)
        val intervalMs = Math.max(1, intervalMin) * 60_000L
        var lastFetch: Long?
        var mem: Bitmap?
        synchronized(redditBmpMap) {
            mem = redditBmpMap.get(scope)
            lastFetch = redditLastFetchMap.get(scope)
        }
        if (mem == null || mem!!.isRecycled()) {
            val maxRes = isMaxResolutionWallpaperEnabled(c)
            val orig = redditOrigCacheFile(c, scope)
            val f = redditCacheFile(c, scope)
            val source = if ((maxRes && orig.exists() && orig.length() > 0)) orig else f
            if (source.exists() && source.length() > 0) {
                val bounds = getPreferredWallpaperBounds(c)
                val targetW = if (maxRes) Math.max(bounds[0], reqW) else Math.max(1280, reqW)
                val targetH = if (maxRes) Math.max(bounds[1], reqH) else Math.max(720, reqH)
                val disk = decodeBitmapFromFile(source, targetW, targetH)
                if (disk != null) {
                    val diskTs =
                        prefs(c)!!.getLong("reddit_wall_ts_" + scope, source.lastModified())
                    synchronized(redditBmpMap) {
                        redditBmpMap.put(scope, disk)
                        if (lastFetch == null) redditLastFetchMap.put(scope, diskTs)
                    }
                    mem = disk
                    lastFetch = diskTs
                }
            }
        }
        if (mem == null || lastFetch == null || (now - lastFetch!! >= intervalMs)) {
            fetchNextRedditWallpaperAsync(c, scope, null)
        }
        return mem
    }

    fun fetchNextRedditWallpaperAsync(c: Context?, scope: String?, onLoaded: Runnable?) {
        if (c == null || scope == null) return
        synchronized(redditFetchingMap) {
            if (onLoaded != null) {
                var q: MutableList<Runnable?>? = redditCallbacksMap[scope]
                if (q == null) {
                    q = ArrayList<Runnable?>()
                    redditCallbacksMap.put(scope, q)
                }
                q.add(onLoaded)
            }
            if (java.lang.Boolean.TRUE == redditFetchingMap.get(scope)) return
            redditFetchingMap.put(scope, true)
        }
        val appCtx = c.getApplicationContext()
        Thread(
                {
                    try {
                        var deck: List<String?>?
                        var idx: Int
                        synchronized(redditUrlDeckMap) {
                            deck = redditUrlDeckMap.get(scope)
                            idx =
                                if (redditDeckIdxMap.containsKey(scope))
                                    redditDeckIdxMap.get(scope)!!
                                else 0
                        }
                        if (deck == null || deck!!.isEmpty() || idx >= deck!!.size) {
                            deck = fetchRedditImageUrls(appCtx, scope)
                            Collections.shuffle(deck)
                            idx = 0
                            synchronized(redditUrlDeckMap) {
                                redditUrlDeckMap.put(scope, deck)
                                redditDeckIdxMap.put(scope, 0)
                            }
                        }
                        var rawBytes: ByteArray? = null
                        var downloaded: Bitmap? = null
                        var winningUrl: String? = null
                        var attempts = 0
                        while (deck != null && idx < deck!!.size && attempts < 10) {
                            val imgUrl = deck!!.get(idx)
                            idx++
                            attempts++
                            synchronized(redditUrlDeckMap) { redditDeckIdxMap.put(scope, idx) }
                            rawBytes = downloadWallpaperBytes(imgUrl)
                            val candidateBmp = decodeDownloadedWallpaperBytes(appCtx, rawBytes)
                            if (candidateBmp != null) {
                                if (candidateBmp.getWidth() < candidateBmp.getHeight()) {
                                    candidateBmp.recycle()
                                    continue
                                }
                                downloaded = candidateBmp
                                winningUrl = imgUrl
                                break
                            }
                        }
                        if (winningUrl != null) {
                            synchronized(redditUrlDeckMap) {
                                redditLastUrlMap.put(scope, winningUrl)
                            }
                        }
                        if (downloaded == null) {
                            // Fallback to curated landscape wallpapers if deck URLs failed
                            val fallbackUrls =
                                getFallbackRedditWallpaperUrls(
                                    isMaxResolutionWallpaperEnabled(appCtx)
                                )
                            Collections.shuffle(fallbackUrls)
                            for (i in 0 until Math.min(4, fallbackUrls.size)) {
                                rawBytes = downloadWallpaperBytes(fallbackUrls.get(i))
                                downloaded = decodeDownloadedWallpaperBytes(appCtx, rawBytes)
                                if (downloaded != null) break
                            }
                        }
                        if (downloaded != null) {
                            val maxRes = isMaxResolutionWallpaperEnabled(appCtx)
                            val origOut = redditOrigCacheFile(appCtx!!, scope)
                            if (rawBytes != null && rawBytes.size > 0) {
                                try {
                                    FileOutputStream(origOut)
                                        .use({ fos ->
                                            fos.write(rawBytes)
                                            fos.flush()
                                        })
                                } catch (ignored: Throwable) {
                                    if (origOut.exists()) origOut.delete()
                                }
                            } else if (origOut.exists()) {
                                origOut.delete()
                            }
                            val cropped = scaleCenterCropOrFit(downloaded, 1920, 1080, true)
                            val out = redditCacheFile(appCtx, scope)
                            FileOutputStream(out)
                                .use({ fos ->
                                    cropped!!.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                                    fos.flush()
                                })
                            val activeBmp: Bitmap?
                            if (maxRes) {
                                activeBmp = downloaded
                                if (cropped != downloaded) cropped!!.recycle()
                            } else {
                                activeBmp = cropped
                                if (cropped != downloaded) downloaded.recycle()
                            }
                            val ts = System.currentTimeMillis()
                            prefs(appCtx)!!
                                .edit()!!
                                .putLong("reddit_wall_ts_" + scope, ts)!!
                                .apply()
                            synchronized(redditBmpMap) {
                                redditBmpMap.put(scope, activeBmp)
                                redditLastFetchMap.put(scope, ts)
                            }
                            val toRun: List<Runnable?>?
                            synchronized(redditFetchingMap) {
                                val q = redditCallbacksMap.remove(scope)
                                toRun =
                                    if (q != null) ArrayList<Runnable?>(q)
                                    else emptyList<Runnable?>()
                            }
                            android.os
                                .Handler(android.os.Looper.getMainLooper())
                                .post({
                                    for (r in toRun!!) {
                                        try {
                                            r!!.run()
                                        } catch (ignored: Throwable) {}
                                    }
                                    val act = MainActivity.activeInstance
                                    if (act != null) {
                                        if (
                                            SCOPE_SCENE == scope &&
                                                Scenes.isScenesLook(act) &&
                                                act.sceneHome != null
                                        ) {
                                            act.sceneHome!!.sceneView!!.onRedditWallpaperUpdated()
                                        } else if (
                                            SCOPE_CLASSIC == scope && !Scenes.isScenesLook(act)
                                        ) {
                                            act.setWallpaper(act.wallStyle)
                                        }
                                    }
                                })
                        }
                    } catch (ignored: Throwable) {} finally {
                        synchronized(redditFetchingMap) { redditFetchingMap.put(scope, false) }
                    }
                },
                "reddit-wallpaper-fetch",
            )
            .start()
    }

    private fun extractRedditPostImageUrl(c: Context?, post: org.json.JSONObject?): String? {
        if (post == null || post.optBoolean("over_18", false) || post.optBoolean("nsfw", false)) {
            return null
        }
        var candidate: String? = null
        var landscapeOk = true
        val preview = post.optJSONObject("preview")
        if (preview != null) {
            val imgs = preview.optJSONArray("images")
            if (imgs != null && imgs.length() > 0) {
                val firstImg = imgs.optJSONObject(0)
                if (firstImg != null) {
                    val source = firstImg.optJSONObject("source")
                    if (source != null) {
                        val w = source.optInt("width", 0)
                        val h = source.optInt("height", 0)
                        if (w >= 1000 && w >= h) {
                            candidate = source.optString("url", "")
                        } else if (w > 0 && h > 0) {
                            landscapeOk = false
                        }
                    }
                }
            }
        }
        if (!landscapeOk) return null
        val directUrl = post.optString("url_overridden_by_dest", post.optString("url", ""))
        val lower = directUrl.toLowerCase(java.util.Locale.US)
        val isDirectImage =
            (lower.endsWith(".jpg") ||
                lower.endsWith(".jpeg") ||
                lower.endsWith(".png") ||
                lower.endsWith(".webp") ||
                lower.contains("i.redd.it/") ||
                lower.contains("i.imgur.com/"))
        if (isDirectImage && !directUrl.isEmpty()) {
            candidate = directUrl
        }
        return if ((candidate != null && !candidate.isEmpty())) candidate.replace("&amp;", "&")
        else null
    }

    private fun fetchRedditImageUrls(c: Context?, scope: String?): List<String?> {
        val dedup = java.util.LinkedHashSet<String?>()
        val cleanSubs = ArrayList<String?>()
        for (rawSub in getRedditSubreddits(c, scope)) {
            if (rawSub == null) continue
            val s =
                rawSub
                    .trim({ it <= ' ' })
                    .replaceFirst(("^/?r/").toRegex(), "")
                    .replace(("[^a-zA-Z0-9_]").toRegex(), "")
            if (!s.isEmpty() && !cleanSubs.contains(s)) cleanSubs.add(s)
        }
        if (cleanSubs.isEmpty()) {
            cleanSubs.add("wallpapers")
            cleanSubs.add("EarthPorn")
        }
        Collections.shuffle(cleanSubs)
        val subLimit = Math.min(4, cleanSubs.size)
        for (sIdx in 0 until subLimit) {
            val sub = cleanSubs.get(sIdx)
            var encSub: String?
            try {
                encSub = java.net.URLEncoder.encode(sub, "UTF-8")
            } catch (e: Exception) {
                encSub = sub
            }

            val endpoints =
                arrayOf<String?>(
                    "https://arctic-shift.photon-reddit.com/api/posts/search?subreddit=" +
                        sub!!.toLowerCase(java.util.Locale.US) +
                        "&limit=40",
                    "https://api.pullpush.io/reddit/search/submission/?subreddit=" +
                        encSub +
                        "&size=40&sort=desc",
                    "https://meme-api.com/gimme/" + encSub + "/25",
                    "https://www.reddit.com/r/" + encSub + "/hot.json?raw_json=1&limit=40",
                )
            for (apiUrl in endpoints) {
                val beforeCount = dedup.size
                var conn: java.net.HttpURLConnection? = null
                try {
                    conn = java.net.URL(apiUrl).openConnection() as java.net.HttpURLConnection?
                    conn!!.setInstanceFollowRedirects(true)
                    conn.setConnectTimeout(8000)
                    conn.setReadTimeout(8000)
                    conn.setRequestProperty(
                        "User-Agent",
                        "android:com.techgenius.tvoslauncher:v2.3.0 (by /u/tvoslauncher)",
                    )
                    conn.setRequestProperty("Accept", "application/json,text/plain,*/*")
                    if (conn.getResponseCode() != 200) continue
                    val bytes: ByteArray?
                    conn.getInputStream()!!.use({ `in` -> bytes = Suggestions.readAll(`in`) })
                    val raw = String(bytes!!, java.nio.charset.StandardCharsets.UTF_8!!)
                    if (raw.trim({ it <= ' ' }).startsWith("<")) continue
                    val root = org.json.JSONObject(raw)
                    val dataArr = root.optJSONArray("data")
                    val memesArr = root.optJSONArray("memes")
                    val dataObj = root.optJSONObject("data")
                    val childrenArr =
                        if (dataObj != null) dataObj.optJSONArray("children") else null
                    if (dataArr != null) {
                        for (i in 0 until dataArr.length()) {
                            val u = extractRedditPostImageUrl(c, dataArr.optJSONObject(i))
                            if (u != null) dedup.add(u)
                        }
                    } else if (memesArr != null) {
                        for (i in 0 until memesArr.length()) {
                            val u = extractRedditPostImageUrl(c, memesArr.optJSONObject(i))
                            if (u != null) dedup.add(u)
                        }
                    } else if (childrenArr != null) {
                        for (i in 0 until childrenArr.length()) {
                            val wrap = childrenArr.optJSONObject(i)
                            val u =
                                extractRedditPostImageUrl(
                                    c,
                                    if (wrap != null) wrap.optJSONObject("data") else null,
                                )
                            if (u != null) dedup.add(u)
                        }
                    }
                } catch (ignored: Throwable) {} finally {
                    if (conn != null) conn.disconnect()
                }
                if (dedup.size > beforeCount) break
            }
        }
        val lastUrl: String?
        synchronized(redditUrlDeckMap) { lastUrl = redditLastUrlMap.get(scope) }
        if (lastUrl != null && dedup.size > 1) {
            dedup.remove(lastUrl)
        }
        val urls = ArrayList<String?>(dedup)
        if (urls.isEmpty()) {
            urls.addAll(getFallbackRedditWallpaperUrls(isMaxResolutionWallpaperEnabled(c)))
        }
        return urls
    }

    private fun getFallbackRedditWallpaperUrls(maxRes: Boolean): List<String?> {
        val q = if (maxRes) "?w=3840&q=95&fit=crop" else "?w=1920&q=85&fit=crop"
        return ArrayList<String?>(
            Arrays.asList<String?>(
                "https://images.unsplash.com/photo-1506744038136-46273834b3fb" + q,
                "https://images.unsplash.com/photo-1470071459604-3b5ec3a7fe05" + q,
                "https://images.unsplash.com/photo-1464822759023-fed622ff2c3b" + q,
                "https://images.unsplash.com/photo-1519681393784-d120267933ba" + q,
                "https://images.unsplash.com/photo-1477959858617-67f85cf4f1df" + q,
                "https://images.unsplash.com/photo-1451187580459-43490279c0fa" + q,
                "https://images.unsplash.com/photo-1493246507139-91e8fad9978e" + q,
                "https://images.unsplash.com/photo-1507525428034-b723cf961d3e" + q,
            )
        )
    }

    private fun downloadWallpaperBytes(urlStr: String?): ByteArray? {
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

    private fun decodeDownloadedWallpaperBytes(c: Context?, data: ByteArray?): Bitmap? {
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

    fun isRedditWallpaperActiveOnCurrentLook(c: Context?): Boolean {
        if (c == null) return false
        val scope = if (Scenes.isScenesLook(c)) SCOPE_SCENE else SCOPE_CLASSIC
        return (isCustomWallpaperEnabled(c, scope) &&
            getCustomWallpaperSubMode(c, scope) == CUSTOM_MODE_REDDIT)
    }

    fun skipToNextRedditWallpaperOnCurrentLook(c: Context?, onUpdated: Runnable?) {
        if (c == null) return
        val scope = if (Scenes.isScenesLook(c)) SCOPE_SCENE else SCOPE_CLASSIC
        fetchNextRedditWallpaperAsync(c, scope, onUpdated)
    }

    private fun scaleCenterCropOrFit(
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

    fun decodeImageOrIco(file: File?, maxW: Int, maxH: Int): Bitmap? {
        if (file == null || !file.exists() || !file.isFile()) return null
        val name = file.getName().toLowerCase(Locale.US)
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

    fun decodeImageOrIcoFromUri(c: Context?, uri: Uri?, maxW: Int, maxH: Int): Bitmap? {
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

    private fun decodeBitmapFromFile(f: File?, maxW: Int, maxH: Int): Bitmap? {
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
    private fun readFileBytes(f: File, maxBytes: Int): ByteArray? {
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

    @Throws(Exception::class)
    private fun readStreamBytes(`is`: InputStream, maxBytes: Int): ByteArray {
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
    fun decodeIcoBytes(data: ByteArray?): Bitmap? {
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

    // ---------------------------------------------------------------- File Selector Dialog

    fun ensureStoragePermissions(a: Activity?) {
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

    fun onActivityResult(reqCode: Int, resCode: Int, data: Intent?): Boolean {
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

    fun showImageFilePicker(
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

    private fun getStorageRoots(c: Context?): Map<String?, File?> {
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

    private fun matchesImageExtension(name: String, allowIco: Boolean): Boolean {
        val low = name.toLowerCase(Locale.US)
        if (low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png")) return true
        return allowIco && low.endsWith(".ico")
    }

    private fun showDirectoryBrowser(
        activity: Activity?,
        title: String?,
        currentDir: File?,
        allowIco: Boolean,
        maxW: Int,
        maxH: Int,
        resetLabel: String?,
        onReset: Runnable?,
        callback: ImagePickedCallback?,
    ) {
        if (activity == null || activity.isFinishing()) return

        val labels = ArrayList<String?>()
        val actions = ArrayList<Runnable?>()

        if (currentDir == null) {
            if (resetLabel != null && onReset != null) {
                labels.add("↺  " + resetLabel)
                actions.add(onReset)
            }
            val roots = getStorageRoots(activity)
            for (entry in roots.entries) {
                val dir = entry.value
                labels.add(entry.key)
                actions.add({
                    showDirectoryBrowser(
                        activity,
                        title,
                        dir,
                        allowIco,
                        maxW,
                        maxH,
                        resetLabel,
                        onReset,
                        callback,
                    )
                })
            }
            labels.add(
                "📂  " + I18n.resourceString(activity, R.string.text_open_system_file_picker)
            )
            actions.add({
                try {
                    pendingSystemPick = PendingSystemPick(activity, allowIco, maxW, maxH, callback)
                    val intent = Intent(Intent.ACTION_GET_CONTENT)
                    intent.setType("image/*")
                    intent.addCategory(Intent.CATEGORY_OPENABLE)
                    activity.startActivityForResult(
                        Intent.createChooser(intent, title),
                        REQ_SYSTEM_FILE_PICKER,
                    )
                } catch (t: Throwable) {
                    pendingSystemPick = null
                    android.widget.Toast.makeText(
                            activity,
                            I18n.resourceString(
                                activity,
                                R.string.text_no_system_file_picker_available_on_this,
                            ),
                            android.widget.Toast.LENGTH_SHORT,
                        )!!
                        .show()
                }
            })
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
            labels.add(
                "⬆️  .. (" + I18n.resourceString(activity, R.string.text_back_to_folders) + ")"
            )
            actions.add({
                val parent = currentDir.getParentFile()
                if (
                    (parent != null &&
                        parent.canRead() &&
                        currentDir.getAbsolutePath() != "/storage/emulated/0" &&
                        currentDir.getAbsolutePath() != "/sdcard")
                ) {
                    showDirectoryBrowser(
                        activity,
                        title,
                        parent,
                        allowIco,
                        maxW,
                        maxH,
                        resetLabel,
                        onReset,
                        callback,
                    )
                } else {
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
            })

            val files = currentDir.listFiles()
            if (files != null && files.size > 0) {
                val dirs = ArrayList<File?>()
                val imgs = ArrayList<File?>()
                for (f in files) {
                    if (f!!.getName().startsWith(".")) continue
                    if (f.isDirectory()) {
                        dirs.add(f)
                    } else if (f.isFile() && matchesImageExtension(f.getName(), allowIco)) {
                        imgs.add(f)
                    }
                }
                Collections.sort<File?>(
                    dirs,
                    { a, b -> a!!.getName().compareTo(b!!.getName(), ignoreCase = true) },
                )
                Collections.sort<File?>(
                    imgs,
                    { a, b -> a!!.getName().compareTo(b!!.getName(), ignoreCase = true) },
                )

                for (d in dirs) {
                    labels.add("📁  " + d!!.getName())
                    actions.add({
                        showDirectoryBrowser(
                            activity,
                            title,
                            d,
                            allowIco,
                            maxW,
                            maxH,
                            resetLabel,
                            onReset,
                            callback,
                        )
                    })
                }
                for (img in imgs) {
                    val kb = Math.max(1L, img!!.length() / 1024L)
                    labels.add("🖼️  " + img.getName() + "  (" + kb + " KB)")
                    actions.add({
                        Thread(
                                {
                                    val decoded = decodeImageOrIco(img, maxW, maxH)
                                    activity.runOnUiThread({
                                        if (decoded != null) {
                                            pendingPickedUri = null
                                            pendingPickedFile = img
                                            try {
                                                callback!!.onImagePicked(decoded)
                                            } finally {
                                                pendingPickedFile = null
                                                pendingPickedUri = null
                                            }
                                        } else {
                                            android.widget.Toast.makeText(
                                                    activity,
                                                    I18n.resourceString(
                                                        activity,
                                                        R.string.text_could_not_decode_image_file,
                                                    ),
                                                    android.widget.Toast.LENGTH_SHORT,
                                                )!!
                                                .show()
                                        }
                                    })
                                },
                                "decode-file",
                            )
                            .start()
                    })
                }
            }
            if (labels.size == 1) {
                val exts = if (allowIco) ".jpg, .jpeg, .png, .ico" else ".jpg, .jpeg, .png"
                labels.add(
                    "ℹ️  " + I18n.resourceString(activity, R.string.folder_no_image_files, exts)
                )
                actions.add({
                    showDirectoryBrowser(
                        activity,
                        title,
                        currentDir,
                        allowIco,
                        maxW,
                        maxH,
                        resetLabel,
                        onReset,
                        callback,
                    )
                })
            }
        }

        val dlgTitle =
            if (currentDir == null)
                title + " (" + (if (allowIco) "JPG, PNG, ICO" else "JPG, PNG") + ")"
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

    fun interface SimpleFolderPickedCallback {
        fun onFolderSelected(folder: File?)
    }

    fun showFolderPicker(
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

    fun showFolderPicker(activity: Activity?, title: String?, callback: FolderPickedCallback?) {
        if (activity == null || activity.isFinishing()) return
        ensureStoragePermissions(activity)
        showFolderBrowser(activity, title, null, callback)
    }

    private fun showFolderBrowser(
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

    private fun resolveDownloadFolder(): File {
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

    @Throws(Exception::class)
    fun buildSettingsBackupJson(c: Context?): String {
        val root = org.json.JSONObject()
        root.put("format", "tvos-launcher-backup")
        root.put("version", 1)
        root.put("timestamp", System.currentTimeMillis())

        val prefNames =
            java.util.LinkedHashSet<String?>(java.util.Arrays.asList<String?>(*KNOWN_PREF_NAMES))
        try {
            val spDir = File(c!!.getApplicationInfo()!!.dataDir, "shared_prefs")
            val files = spDir.listFiles()
            if (files != null) {
                for (f in files) {
                    val n = f!!.getName()
                    if (n.endsWith(".xml")) {
                        prefNames.add(n.substring(0, n.length - 4))
                    }
                }
            }
        } catch (ignored: Throwable) {}

        val prefsObj = org.json.JSONObject()
        for (pName in prefNames) {
            if (pName == null || pName.isEmpty()) continue
            val sp = c!!.getSharedPreferences(pName, Context.MODE_PRIVATE)
            val all = sp!!.getAll()
            if (all == null || all.isEmpty()) continue

            val entriesObj = org.json.JSONObject()
            for (entry in all.entries) {
                val k = entry.key
                val v = entry.value
                if (k == null || v == null) continue
                val item = org.json.JSONObject()
                if (v is Boolean) {
                    item.put("t", "bool")
                    item.put("v", v as Boolean?)
                } else if (v is Int) {
                    item.put("t", "int")
                    item.put("v", v as Int?)
                } else if (v is Long) {
                    item.put("t", "long")
                    item.put("v", v as Long?)
                } else if (v is Float) {
                    item.put("t", "float")
                    item.put("v", (v as Float).toDouble())
                } else if (v is String) {
                    item.put("t", "string")
                    item.put("v", v as String?)
                } else if (v is Set<*>) {
                    item.put("t", "set")
                    val arr = org.json.JSONArray()
                    for (elem in (v as Set<*>?)!!) {
                        if (elem != null) arr.put(elem.toString())
                    }
                    item.put("v", arr)
                } else {
                    continue
                }
                entriesObj.put(k, item)
            }
            if (entriesObj.length() > 0) {
                prefsObj.put(pName, entriesObj)
            }
        }
        root.put("prefs", prefsObj)
        return root.toString(2)
    }

    @Throws(Exception::class)
    fun applySettingsBackupJson(c: Context?, jsonText: String?): Boolean {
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

    fun backupSettingsToDownload(activity: Activity?, onDone: Runnable?) {
        if (activity == null || activity.isFinishing()) return
        ensureStoragePermissions(activity)
        Thread(
                {
                    val dlDir = resolveDownloadFolder()
                    val outFile = File(dlDir, SETTINGS_BACKUP_FILENAME)
                    var ok = false
                    var errMsg: String? = null
                    try {
                        val json = buildSettingsBackupJson(activity)
                        val bytes = json.toByteArray(java.nio.charset.StandardCharsets.UTF_8)
                        try {
                            if (!dlDir.exists()) dlDir.mkdirs()
                            FileOutputStream(outFile, false)
                                .use({ fos ->
                                    fos.write(bytes)
                                    fos.flush()
                                })
                            ok = outFile.exists() && outFile.length() > 0
                        } catch (writeErr: Throwable) {
                            errMsg = writeErr.message
                            // Fallback on Android 10+ Scoped Storage if direct file write to
                            // existing file was blocked
                            if (Build.VERSION.SDK_INT >= 29) {
                                try {
                                    val cr = activity.getContentResolver()
                                    try {
                                        cr!!.delete(
                                            android.provider.MediaStore.Downloads
                                                .EXTERNAL_CONTENT_URI,
                                            android.provider.MediaStore.MediaColumns.DISPLAY_NAME +
                                                "=?",
                                            arrayOf<String?>(SETTINGS_BACKUP_FILENAME),
                                        )
                                    } catch (ignored: Throwable) {}

                                    val cv = android.content.ContentValues()
                                    cv.put(
                                        android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                                        SETTINGS_BACKUP_FILENAME,
                                    )
                                    cv.put(
                                        android.provider.MediaStore.MediaColumns.MIME_TYPE,
                                        "application/json",
                                    )
                                    cv.put(
                                        android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                                        Environment.DIRECTORY_DOWNLOADS,
                                    )
                                    val uri =
                                        cr!!.insert(
                                            android.provider.MediaStore.Downloads
                                                .EXTERNAL_CONTENT_URI,
                                            cv,
                                        )
                                    if (uri != null) {
                                        cr.openOutputStream(uri, "w")!!.use({ os ->
                                            if (os != null) {
                                                os.write(bytes)
                                                os.flush()
                                                ok = true
                                            }
                                        })
                                    }
                                } catch (msErr: Throwable) {
                                    errMsg = msErr.message
                                }
                            }
                        }
                    } catch (e: Throwable) {
                        errMsg = e.message
                    }

                    val success = ok
                    val finalPath =
                        "Download/" +
                            SETTINGS_BACKUP_FILENAME +
                            "\n(" +
                            outFile.getAbsolutePath() +
                            ")"
                    val finalErr = errMsg
                    activity.runOnUiThread({
                        if (activity.isFinishing()) return@runOnUiThread
                        if (onDone != null) onDone.run()
                        if (success) {
                            AlertDialog.Builder(
                                    activity,
                                    android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                )
                                .setTitle(
                                    I18n.resourceString(activity, R.string.text_settings_backed_up)
                                )!!
                                .setMessage(
                                    I18n.resourceString(
                                        activity,
                                        R.string
                                            .message_your_current_tvos_launcher_settings_have_been_sa,
                                        finalPath,
                                    )
                                )!!
                                .setPositiveButton(
                                    I18n.resourceString(activity, R.string.text_ok),
                                    null,
                                )!!
                                .show()
                        } else {
                            AlertDialog.Builder(
                                    activity,
                                    android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                )
                                .setTitle(
                                    I18n.resourceString(activity, R.string.text_backup_failed)
                                )!!
                                .setMessage(
                                    I18n.resourceString(
                                        activity,
                                        R.string.settings_backup_write_failed,
                                        if (finalErr != null) "\n\n" + finalErr else "",
                                        SETTINGS_BACKUP_FILENAME,
                                    )
                                )!!
                                .setPositiveButton(
                                    I18n.resourceString(
                                        activity,
                                        R.string.text_grant_storage_access,
                                    ),
                                    { d, w ->
                                        if (Build.VERSION.SDK_INT >= 30) {
                                            try {
                                                activity.startActivity(
                                                    Intent(
                                                        Settings
                                                            .ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                                        Uri.parse(
                                                            "package:" + activity.getPackageName()!!
                                                        ),
                                                    )
                                                )
                                                return@setPositiveButton
                                            } catch (ignored: Throwable) {}
                                        }
                                        ensureStoragePermissions(activity)
                                    },
                                )!!
                                .setNegativeButton(
                                    I18n.resourceString(activity, R.string.text_cancel),
                                    null,
                                )!!
                                .show()
                        }
                    })
                },
                "settings-backup",
            )
            .start()
    }

    fun showRestoreSettingsPicker(activity: Activity?, onRestored: Runnable?) {
        if (activity == null || activity.isFinishing()) return
        ensureStoragePermissions(activity)
        showRestoreFolderBrowser(activity, null, onRestored)
    }

    private fun showRestoreFolderBrowser(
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
                    } else if (f.isFile() && f.getName().toLowerCase(Locale.US).endsWith(".json")) {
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

    private fun restoreSettingsFromFile(activity: Activity?, file: File?, onRestored: Runnable?) {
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

    /**
     * Drops cached static bitmap references on memory trim so GC can reclaim them when
     * backgrounded.
     */
    fun clearTransientCaches() {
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
}
