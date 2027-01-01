package com.techgenius.tvoslauncher.ui

import android.app.Activity
import android.content.Context
import android.graphics.Point
import android.os.Build
import android.util.TypedValue
import android.view.Display
import android.view.WindowManager
import android.widget.TextView

/**
 * Resolution-independent sizing. The launcher is designed on a 960x540 grid (tvOS points / 2);
 * every size scales with the connected display's actual resolution, not its declared density, so
 * 720p, 1080p and 4K outputs (and any density setting) get the same proportions.
 */
object Ui {

    private val FONTS = java.util.HashMap<String?, android.graphics.Typeface?>()

    /**
     * Background thread pool whose idle threads automatically exit after `keepAliveSec` seconds and
     * run at background priority so UI / RenderThread frames are never starved.
     */
    fun newIdlePool(
        maxThreads: Int,
        keepAliveSec: Long,
        namePrefix: String?,
    ): java.util.concurrent.ExecutorService {
        val seq = java.util.concurrent.atomic.AtomicInteger(1)
        val ex =
            java.util.concurrent.ThreadPoolExecutor(
                Math.max(1, maxThreads),
                Math.max(1, maxThreads),
                Math.max(5L, keepAliveSec),
                java.util.concurrent.TimeUnit.SECONDS,
                java.util.concurrent.LinkedBlockingQueue<Runnable?>(),
                { r ->
                    val t =
                        Thread(
                            {
                                try {
                                    android.os.Process.setThreadPriority(
                                        android.os.Process.THREAD_PRIORITY_BACKGROUND
                                    )
                                } catch (ignored: Throwable) {}

                                r!!.run()
                            },
                            namePrefix + "-" + seq.getAndIncrement(),
                        )
                    t.setDaemon(true)
                    t
                },
            )
        ex.allowCoreThreadTimeOut(true)
        return ex
    }

    /** Display size in pixels for the window this context is shown on. */
    fun screen(c: Context): Point {
        val p = Point()
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
        var d: Display? =
            if (Build.VERSION.SDK_INT >= 30 && c is Activity) (c as Activity).getDisplay()
            else wm!!.getDefaultDisplay()
        if (d == null) d = wm!!.getDefaultDisplay()
        d!!.getRealSize(p)
        if (p.x < p.y)
            p.set(p.y, p.x) // TVs are landscape; guard against a transient portrait report
        return p
    }

    /**
     * Pixels per design unit (1 unit = 1/960 of the screen width, capped by height for odd aspect
     * ratios).
     */
    fun unit(c: Context?): Float {
        val p = screen(c!!)
        return Math.min(p.x / 960f, p.y / 540f)
    }

    fun px(c: Context?, units: Float): Int {
        return Math.round(units * unit(c))
    }

    /**
     * Inter (OFL, bundled): the closest open font to Apple's SF. "display" is Inter Display Bold
     * for large titles; "regular", "medium", "semibold" for UI and body text.
     */
    fun font(c: Context?, weight: String?): android.graphics.Typeface? {
        var t: android.graphics.Typeface? = FONTS.get(weight)
        if (t == null) {
            val file =
                if (weight == "clock") "Antonio-Light"
                else if (weight == "clock_duo") "Bahnschrift"
                else if (weight == "clock_rounded") "VarelaRound-Regular"
                else if (weight == "display") "InterDisplay-Bold"
                else if (weight == "medium") "Inter-Medium"
                else if (weight == "semibold") "Inter-SemiBold" else "Inter-Regular"
            try {
                t =
                    android.graphics.Typeface.createFromAsset(
                        c!!.getAssets(),
                        "fonts/" + file + ".ttf",
                    )
            } catch (e: RuntimeException) {
                try {
                    t =
                        android.graphics.Typeface.createFromAsset(
                            c!!.getAssets(),
                            "fonts\\" + file + ".ttf",
                        )
                } catch (e2: RuntimeException) {
                    t = android.graphics.Typeface.DEFAULT
                }
            }

            FONTS.put(weight, t)
        }
        return t
    }

    /**
     * Small, heavily blurred copy of an image (box blur, several passes). Used as the backdrop that
     * Liquid Glass surfaces sample; at this size it costs a few milliseconds.
     */
    fun blur(
        src: android.graphics.Bitmap?,
        w: Int,
        h: Int,
        radius: Int,
        passes: Int,
    ): android.graphics.Bitmap? {
        if (src == null || src.isRecycled()) return null
        val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.drawBitmap(
            src,
            null,
            android.graphics.Rect(0, 0, w, h),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
        )
        blurInPlace(b, w, h, radius, passes)
        return b
    }

    /**
     * Liquid Glass backdrop: blurred image with boosted saturation and a slight lift, baked in a
     * single bitmap.
     */
    fun glassBackdrop(src: android.graphics.Bitmap?, w: Int, h: Int): android.graphics.Bitmap? {
        if (src == null || src.isRecycled()) return null
        val out =
            android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val cm = android.graphics.ColorMatrix()
        cm.setSaturation(1.6f)
        cm.postConcat(
            android.graphics.ColorMatrix(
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
        val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        p.setColorFilter(android.graphics.ColorMatrixColorFilter(cm))
        android.graphics.Canvas(out).drawBitmap(src, null, android.graphics.Rect(0, 0, w, h), p)
        blurInPlace(out, w, h, 3, 3)
        return out
    }

    private fun blurInPlace(b: android.graphics.Bitmap, w: Int, h: Int, radius: Int, passes: Int) {
        val px = IntArray(w * h)
        val tmp = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        for (p in 0 until passes) {
            boxBlur(px, tmp, w, h, radius, true)
            boxBlur(tmp, px, w, h, radius, false)
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun boxBlur(
        `in`: IntArray?,
        out: IntArray?,
        w: Int,
        h: Int,
        r: Int,
        horizontal: Boolean,
    ) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        for (l in 0 until lines) {
            var ra = 0
            var ga = 0
            var ba = 0
            var n = 0
            for (i in -r..r) {
                val k = Math.max(0, Math.min(len - 1, i))
                val c = `in`!![if (horizontal) l * w + k else k * w + l]
                ra += (c shr 16) and 0xFF
                ga += (c shr 8) and 0xFF
                ba += c and 0xFF
                n++
            }
            for (i in 0 until len) {
                out!![if (horizontal) l * w + i else i * w + l] =
                    -0x1000000 or ((ra / n) shl 16) or ((ga / n) shl 8) or (ba / n)
                val outI = Math.max(0, Math.min(len - 1, i - r))
                val inI = Math.max(0, Math.min(len - 1, i + r + 1))
                val co = `in`!![if (horizontal) l * w + outI else outI * w + l]
                val ci = `in`[if (horizontal) l * w + inI else inI * w + l]
                ra += ((ci shr 16) and 0xFF) - ((co shr 16) and 0xFF)
                ga += ((ci shr 8) and 0xFF) - ((co shr 8) and 0xFF)
                ba += (ci and 0xFF) - (co and 0xFF)
            }
        }
    }

    /** Text sized in design units so type scales with the display like everything else. */
    fun textSize(t: TextView, units: Float) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, units * unit(t.getContext()))
    }

    /**
     * Configures a dialog EditText for Android TV:
     * 1. Prevents the background window or dialog from shifting/panning when the keyboard opens.
     * 2. Closes the on-screen keyboard when the user clicks Done / OK / Enter on the keyboard,
     *    moving focus to the dialog's positive action button instead of requiring Back.
     */
    fun setupDialogEditText(`in`: android.widget.EditText?, dlg: android.app.AlertDialog?) {
        if (`in` == null) return
        val ctx = `in`.getContext()
        if (ctx is Activity) {
            val aw = (ctx as Activity).getWindow()
            if (aw != null) {
                aw.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            }
        }
        if (dlg != null && dlg.getWindow() != null) {
            dlg.getWindow()!!.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
        `in`.setSingleLine(true)
        `in`.setImeOptions(
            (android.view.inputmethod.EditorInfo.IME_ACTION_DONE or
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        )

        val closeImeAndFocusButton = Runnable {
            try {
                val imm =
                    `in`.getContext()!!.getSystemService(Context.INPUT_METHOD_SERVICE)
                        as android.view.inputmethod.InputMethodManager?
                if (imm != null) {
                    imm.hideSoftInputFromWindow(`in`.getWindowToken(), 0)
                    if (`in`.getApplicationWindowToken() != null) {
                        imm.hideSoftInputFromWindow(`in`.getApplicationWindowToken(), 0)
                    }
                }
            } catch (ignored: Throwable) {}

            if (dlg != null) {
                val pos = dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                if (pos != null && pos.getVisibility() == android.view.View.VISIBLE) {
                    pos.setFocusable(true)
                    pos.setFocusableInTouchMode(true)
                    pos.requestFocus()
                }
            }
        }

        `in`.setOnEditorActionListener({ v, actionId, event ->
            if (
                (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
                    actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO ||
                    actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH ||
                    actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND ||
                    actionId == android.view.inputmethod.EditorInfo.IME_ACTION_NEXT ||
                    actionId == android.view.inputmethod.EditorInfo.IME_NULL ||
                    ((event != null &&
                        ((event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER ||
                            event.getKeyCode() == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)))))
            ) {
                closeImeAndFocusButton.run()
                return@setOnEditorActionListener true
            }
            false
        })

        `in`.setOnKeyListener({ v, keyCode, event ->
            if (
                (keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                    keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)
            ) {
                if (event!!.getAction() == android.view.KeyEvent.ACTION_UP) {
                    closeImeAndFocusButton.run()
                }
                return@setOnKeyListener true
            }
            false
        })
    }
}
