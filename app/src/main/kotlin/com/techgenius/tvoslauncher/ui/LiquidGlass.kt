package com.techgenius.tvoslauncher.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

/**
 * Liquid Glass (iOS/tvOS 26), drawn from what is actually behind the surface: a blurred,
 * colour-boosted copy of the backdrop aligned to the surface's screen position; a band along
 * the edges that magnifies it (lensing, like thick glass); a light tint; and a specular rim
 * that is bright top-left and softer bottom-right. No grain.
 */
class LiquidGlass(
    val r: Float,
    val baseTint: Int,
    val backdrop: Backdrop?,
    val screenW: Int,
    val screenH: Int,
    val density: Float,
) : Drawable() {
    var lens: Float = 0.toFloat()
    var rimStrength = 1f
    // Every layer is a single rounded-rect draw (shader-filled), which the GPU does cheaply;
    // there is no clipping and no off-screen/software rendering at draw time.
    val body = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val lens1 = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val lens2 = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    val rim = Paint(Paint.ANTI_ALIAS_FLAG)
    val dockRimV = Paint(Paint.ANTI_ALIAS_FLAG)
    val dockOuterShadow = Paint(Paint.ANTI_ALIAS_FLAG)
    val dockDepth = Paint(Paint.ANTI_ALIAS_FLAG)
    val box = android.graphics.RectF()
    val tmp = android.graphics.RectF()
    val m = android.graphics.Matrix()
    val loc = IntArray(2)
    var shaderFor: Bitmap? = null
    var shader1: android.graphics.BitmapShader? = null
    var shader2: android.graphics.BitmapShader? = null
    var shader3: android.graphics.BitmapShader? = null

    @JvmField var lit: Boolean = false
    var adaptive: Boolean = false
    var clearDockGlass: Boolean = false
    var adaptiveTint: Int = 0
    var minBlack: Int = 0
    var lumFor: Bitmap? = null
    var matFor: Bitmap? = null
    var lumX = Integer.MIN_VALUE
    var lumY: Int = 0
    var matLocX = Integer.MIN_VALUE
    var matLocY = Integer.MIN_VALUE
    var matBoxW = -1f
    var matBoxH = -1f
    internal var bakedBmp: Bitmap? = null
    internal var bakedFor: Bitmap? = null
    internal var bakedLocX = Integer.MIN_VALUE
    internal var bakedLocY = Integer.MIN_VALUE
    internal var bakedW = -1f
    internal var bakedH = -1f
    internal var bakedLit: Boolean = false
    internal var bakedTint: Int = 0
    internal var stableDraws: Int = 0
    val sample = IntArray(64)

    fun interface Backdrop {
        fun get(): Bitmap?
    }

    init {
        fill.setColor(baseTint)
        lens1.setStyle(Paint.Style.STROKE)
        lens2.setStyle(Paint.Style.STROKE)
        lens1.setAlpha(150)
        lens2.setAlpha(150)
        rim.setStyle(Paint.Style.STROKE)
        rim.setStrokeWidth(1.1f * density)
        dockRimV.setStyle(Paint.Style.STROKE)
        dockRimV.setStrokeWidth(1.15f * density)
        dockOuterShadow.setStyle(Paint.Style.STROKE)
        dockOuterShadow.setStrokeWidth(0.85f * density)
        dockOuterShadow.setColor(0x34000000)
    }

    fun releaseBake() {
        bakedBmp = null
        bakedFor = null
        bakedW = -1f
        bakedH = -1f
        stableDraws = 0
    }

    /** Never lighter than this much black: for text-heavy tiles (Control Center). */
    fun darker(alpha: Int): LiquidGlass {
        minBlack = alpha
        if (!lit && (backdrop == null || backdrop.get() == null)) {
            fill.setColor((alpha shl 24) or 0x161822)
        }
        return this
    }

    /**
     * Glass for small controls (Liquid Glass "regular"): the tint follows the brightness behind
     * it \u2014 darker over bright artwork so white text stays legible, a light frost over dark
     * artwork so the control stays visible.
     */
    fun adaptive(): LiquidGlass {
        adaptive = true
        return this
    }

    fun setLit(lit: Boolean) {
        this.lit = lit
        fill.setColor(
            if (lit) 0x52FFFFFF
            else if (adaptive && adaptiveTint != 0) adaptiveTint else baseTint
        )
        invalidateSelf()
    }

    /** Average luminance (0..1) of the backdrop under this surface, from 4x4 samples. */
    fun luminanceBehind(b: Bitmap): Float {
        val sx = b.getWidth() / screenW.toFloat()
        val sy = b.getHeight() / screenH.toFloat()
        val x0 = Math.max(0, ((loc[0] + box.left) * sx).toInt())
        val y0 = Math.max(0, ((loc[1] + box.top) * sy).toInt())
        val x1 = Math.min(b.getWidth() - 1, ((loc[0] + box.right) * sx).toInt())
        val y1 = Math.min(b.getHeight() - 1, ((loc[1] + box.bottom) * sy).toInt())
        if (x1 < x0 || y1 < y0) return 0.3f
        var sum = 0f
        for (j in 0..3) {
            val py = y0 + (y1 - y0) * j / 3
            for (i in 0..3) {
                val px = b.getPixel(x0 + (x1 - x0) * i / 3, py)
                sum +=
                    (0.2126f * Color.red(px) +
                        0.7152f * Color.green(px) +
                        0.0722f * Color.blue(px)) / 255f
            }
        }
        return sum / 16f
    }

    fun rimA(a: Int): Int {
        return (Math.round(a * rimStrength) shl 24) or 0xFFFFFF
    }

    protected override fun onBoundsChange(b: Rect) {
        box.set(b)
        matBoxW = -1f
        releaseBake()
        val h = box.height()
        if (clearDockGlass) {
            glow.setShader(
                LinearGradient(
                    0f,
                    box.top,
                    0f,
                    box.top + h * 0.45f,
                    intArrayOf(0x26FFFFFF, 0x08FFFFFF, 0x00FFFFFF),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )
            dockDepth.setShader(
                LinearGradient(
                    0f,
                    box.top + h * 0.50f,
                    0f,
                    box.bottom,
                    0x00000000,
                    0x1C000000,
                    Shader.TileMode.CLAMP,
                )
            )
            rim.setShader(
                LinearGradient(
                    box.left,
                    box.top,
                    box.right,
                    box.bottom,
                    intArrayOf(rimA(0xE8), rimA(0x52), rimA(0x1C), rimA(0x36), rimA(0xB8)),
                    floatArrayOf(0f, 0.20f, 0.50f, 0.80f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )
            dockRimV.setShader(
                LinearGradient(
                    0f,
                    box.top,
                    0f,
                    box.bottom,
                    intArrayOf(rimA(0x96), rimA(0x18), rimA(0x10), rimA(0x52)),
                    floatArrayOf(0f, 0.22f, 0.78f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )
            val l = Math.min(lens, Math.min(box.width(), box.height()) / 2.6f)
            lens1.setStrokeWidth(l)
            lens1.setAlpha(190)
        } else {
            glow.setShader(
                LinearGradient(
                    0f,
                    box.top,
                    0f,
                    box.top + h * 0.5f,
                    0x1FFFFFFF,
                    0x00FFFFFF,
                    Shader.TileMode.CLAMP,
                )
            )
            rim.setShader(
                LinearGradient(
                    box.left,
                    box.top,
                    box.right,
                    box.bottom,
                    intArrayOf(rimA(0xD9), rimA(0x40), rimA(0x14), rimA(0x26), rimA(0x8C)),
                    floatArrayOf(0f, 0.22f, 0.5f, 0.78f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )
            val l = Math.min(lens, Math.min(box.width(), box.height()) / 3f)
            lens1.setStrokeWidth(l)
        }
    }

    /**
     * Maps the full-screen backdrop onto this surface's on-screen spot, optionally magnified.
     */
    fun place(sh: android.graphics.BitmapShader?, b: Bitmap, zoom: Float) {
        m.reset()
        m.setScale(screenW / b.getWidth().toFloat(), screenH / b.getHeight().toFloat())
        m.postTranslate(box.left - loc[0], box.top - loc[1])
        if (zoom != 1f) m.postScale(zoom, zoom, box.centerX(), box.centerY())
        sh!!.setLocalMatrix(m)
    }

    public override fun draw(c: Canvas) {
        val b = if (backdrop != null) backdrop.get() else null
        val cb = getCallback()
        var animatingView = false
        if (cb is View) {
            val vw = cb as View?
            vw!!.getLocationOnScreen(loc)
            animatingView =
                ((vw.getScaleX() != 1f ||
                    vw.getScaleY() != 1f ||
                    vw.getTranslationX() != 0f ||
                    vw.getTranslationY() != 0f))
        }
        if (
            (bakedBmp != null &&
                !bakedBmp!!.isRecycled() &&
                b == bakedFor &&
                box.width() == bakedW &&
                box.height() == bakedH &&
                lit == bakedLit &&
                fill.getColor() == bakedTint &&
                Math.abs(loc[0] - bakedLocX) <= 32 &&
                Math.abs(loc[1] - bakedLocY) <= 32)
        ) {
            c.drawBitmap(bakedBmp!!, box.left, box.top, null)
            return
        }
        if (b != null && !b.isRecycled()) {
            if (b != shaderFor) {
                shader1 =
                    android.graphics.BitmapShader(
                        b,
                        Shader.TileMode.CLAMP,
                        Shader.TileMode.CLAMP,
                    )
                if (!adaptive && !lowRamMode && lens > 0) {
                    shader2 =
                        android.graphics.BitmapShader(
                            b,
                            Shader.TileMode.CLAMP,
                            Shader.TileMode.CLAMP,
                        )
                    lens1.setShader(shader2)
                }
                body.setShader(shader1)
                shaderFor = b
                matFor = null
            }
            if (
                adaptive &&
                    (b != lumFor ||
                        Math.abs(loc[0] - lumX) > 32 ||
                        Math.abs(loc[1] - lumY) > 32)
            ) {
                lumFor = b
                lumX = loc[0]
                lumY = loc[1]
                var t = tintFor(luminanceBehind(b))
                if (minBlack > 0) {
                    val black = (t and 0xFFFFFF) == 0
                    t = (if (black) Math.max(t.ushr(24), minBlack) else minBlack) shl 24
                }
                if (t != adaptiveTint) {
                    adaptiveTint = t
                    if (!lit) fill.setColor(t)
                }
            }
            if (
                (b != matFor ||
                    loc[0] != matLocX ||
                    loc[1] != matLocY ||
                    box.width() != matBoxW ||
                    box.height() != matBoxH)
            ) {
                matFor = b
                matLocX = loc[0]
                matLocY = loc[1]
                matBoxW = box.width()
                matBoxH = box.height()
                place(shader1, b, 1f)
                if (!adaptive && !lowRamMode && lens > 0 && shader2 != null) {
                    place(shader2, b, if (clearDockGlass) 1.07f else 1.04f)
                }
            }
        } else if (!lit && minBlack > 0) {
            fill.setColor((minBlack shl 24) or 0x161822)
        }

        val curTint = fill.getColor()
        val sameState =
            ((b == bakedFor &&
                loc[0] == bakedLocX &&
                loc[1] == bakedLocY &&
                box.width() == bakedW &&
                box.height() == bakedH &&
                lit == bakedLit &&
                curTint == bakedTint))
        if (sameState) {
            if (bakedBmp != null && !bakedBmp!!.isRecycled()) {
                c.drawBitmap(bakedBmp!!, box.left, box.top, null)
                return
            }
            if (!lowRamMode && !animatingView && stableDraws >= 1) {
                val nowNs = System.nanoTime()
                if (nowNs - lastBakeNs >= 14_000_000L) {
                    val bw = Math.round(box.width())
                    val bh = Math.round(box.height())
                    if (bw > 0 && bh > 0 && bw.toLong() * bh <= 600_000L) {
                        try {
                            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                            val bc = Canvas(bmp)
                            if (box.left != 0f || box.top != 0f)
                                bc.translate(-box.left, -box.top)
                            drawLayers(bc, b)
                            bakedBmp = bmp
                            lastBakeNs = nowNs
                            synchronized(BAKED_INSTANCES) { BAKED_INSTANCES.add(this) }
                            c.drawBitmap(bakedBmp!!, box.left, box.top, null)
                            return
                        } catch (ignored: Throwable) {
                            bakedBmp = null
                        }
                    }
                }
            }
            stableDraws++
        } else {
            bakedBmp = null
            bakedFor = b
            bakedLocX = loc[0]
            bakedLocY = loc[1]
            bakedW = box.width()
            bakedH = box.height()
            bakedLit = lit
            bakedTint = curTint
            stableDraws = if (animatingView) 0 else 1
        }
        drawLayers(c, b)
    }

    internal fun drawLayers(c: Canvas?, b: Bitmap?) {
        if (b != null && !b.isRecycled()) {
            body.setAlpha(if (clearDockGlass) 155 else 255)
            c!!.drawRoundRect(box, r, r, body)
            if (!adaptive && !lowRamMode && lens > 0 && shader2 != null) {
                val w1 = lens1.getStrokeWidth()
                tmp.set(
                    box.left + w1 / 2,
                    box.top + w1 / 2,
                    box.right - w1 / 2,
                    box.bottom - w1 / 2,
                )
                c.drawRoundRect(tmp, Math.max(0f, r - w1 / 2), Math.max(0f, r - w1 / 2), lens1)
            }
        }
        c!!.drawRoundRect(box, r, r, fill)
        if (clearDockGlass) {
            c.drawRoundRect(box, r, r, dockDepth)
        }
        c.drawRoundRect(box, r, r, glow)
        if (clearDockGlass) {
            val oin = dockOuterShadow.getStrokeWidth() / 2f
            c.drawRoundRect(
                box.left + oin,
                box.top + oin,
                box.right - oin,
                box.bottom - oin,
                Math.max(0f, r - oin),
                Math.max(0f, r - oin),
                dockOuterShadow,
            )
            val `in` = rim.getStrokeWidth() / 2f
            c.drawRoundRect(
                box.left + `in`,
                box.top + `in`,
                box.right - `in`,
                box.bottom - `in`,
                Math.max(0f, r - `in`),
                Math.max(0f, r - `in`),
                dockRimV,
            )
            c.drawRoundRect(
                box.left + `in`,
                box.top + `in`,
                box.right - `in`,
                box.bottom - `in`,
                Math.max(0f, r - `in`),
                Math.max(0f, r - `in`),
                rim,
            )
        } else {
            val `in` = rim.getStrokeWidth() / 2f
            c.drawRoundRect(
                box.left + `in`,
                box.top + `in`,
                box.right - `in`,
                box.bottom - `in`,
                r - `in`,
                r - `in`,
                rim,
            )
        }
    }

    public override fun setAlpha(a: Int) {}

    public override fun setColorFilter(cf: android.graphics.ColorFilter?) {}

    public override fun getOpacity(): Int {
        return android.graphics.PixelFormat.TRANSLUCENT
    }

    companion object {
        var lowRamMode: Boolean = false

        internal val BAKED_INSTANCES =
            java.util.Collections.newSetFromMap<LiquidGlass?>(
                java.util.WeakHashMap<LiquidGlass?, Boolean?>()
            )
        internal var lastBakeNs: Long = 0

        fun clearBakedCaches() {
            synchronized(BAKED_INSTANCES) {
                for (lg in BAKED_INSTANCES) {
                    if (lg != null) lg.releaseBake()
                }
                BAKED_INSTANCES.clear()
            }
        }

        fun tintFor(lum: Float): Int {
            if (lum >= 0.45f) { // bright: darken, up to 36% black
                val a = Math.round(0x1F + (Math.min(lum, 0.85f) - 0.45f) / 0.4f * (0x5C - 0x1F))
                return a shl 24
            }
            val a =
                Math.round((0.45f - Math.max(lum, 0.05f)) / 0.4f * 0x24) // dark: light frost
            return (a shl 24) or 0xFFFFFF
        }
    }
}
