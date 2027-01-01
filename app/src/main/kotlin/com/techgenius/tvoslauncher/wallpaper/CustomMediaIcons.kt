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
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia.ImagePickedCallback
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

internal fun CustomMedia.iconFile(c: Context, key: String?, pkg: String?): File {
    val dir = File(c.getFilesDir(), "custom_icons")
    if (!dir.exists()) dir.mkdirs()
    return File(dir, safeKey(key, pkg) + ".png")
}

internal fun CustomMedia.hasCustomAppIcon(c: Context?, key: String?, pkg: String?): Boolean {
    if (c == null) return false
    val f = iconFile(c, key, pkg)
    return f.exists() && f.length() > 0
}

internal fun CustomMedia.getCustomAppIcon(c: Context?, key: String?, pkg: String?): Bitmap? {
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

internal fun CustomMedia.setCustomAppIcon(c: Context?, key: String?, pkg: String?, raw: Bitmap?): Boolean {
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
internal fun CustomMedia.renderEditedAppIcon(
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
internal fun CustomMedia.showAppIconEditor(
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

/**
 * Trims transparent padding/drop-shadow margins around PNG/ICO app icons and scales the icon to
 * completely fill the target dimensions so custom PNG icons match the full app icon size.
 */
internal fun CustomMedia.prepareFullBleedAppIcon(raw: Bitmap?, targetW: Int, targetH: Int): Bitmap? {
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

internal fun CustomMedia.clearCustomAppIcon(c: Context?, key: String?, pkg: String?) {
    if (c == null) return
    val sk = safeKey(key, pkg)
    synchronized(ICON_CACHE) { ICON_CACHE.remove(sk) }
    val f = iconFile(c, key, pkg)
    if (f.exists()) f.delete()
}

/** Creates a 360x216 banner Bitmap for Classic mode from a custom app icon bitmap. */
internal fun CustomMedia.buildClassicBannerFromCustomIcon(rawIcon: Bitmap?, fallbackColor: Int): Bitmap? {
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
