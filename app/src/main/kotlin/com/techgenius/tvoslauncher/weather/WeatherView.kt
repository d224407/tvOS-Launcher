package com.techgenius.tvoslauncher.weather

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui

/**
 * Weather drawn on a glass surface, in Apple Weather's layout. Compact: the overview under the
 * status row - place, icon, temperature, condition, high/low and five small day columns. Full: the
 * forecast opened from it - a centred header, the next hours and a 5-day list with temperature
 * range bars coloured from cool blue to hot red.
 */
class WeatherView(c: Context?, val full: Boolean, val u: Float) : View(c) {
    @JvmField var data: Weather.Data? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val regular: android.graphics.Typeface?
    private val medium: android.graphics.Typeface?
    private val semibold: android.graphics.Typeface?
    private val r = RectF()

    init {
        regular = Ui.font(c, "regular")
        medium = Ui.font(c, "medium")
        semibold = Ui.font(c, "semibold")
    }

    fun setData(d: Weather.Data?) {
        data = d
        invalidate()
    }

    protected override fun onDraw(c: Canvas) {
        val ctx = getContext()
        if (data == null) {
            text(
                c,
                I18n.resourceString(ctx, R.string.text_getting_the_weather),
                getWidth() / 2f,
                getHeight() / 2f + 5 * u,
                13f,
                medium,
                0.7f,
                Paint.Align.CENTER,
            )
            return
        }
        if (full) drawFull(c) else drawCompact(c)
    }

    /** A small glass pill: icon, temperature, then condition over place and high/low. */
    private fun drawCompact(c: Canvas?) {
        val ctx = getContext()
        val d = data
        val h = getHeight().toFloat()
        val pad = 12 * u
        val `is` = 30 * u
        icon(c!!, d!!.code, d.day, pad, (h - `is`) / 2f, `is`)
        val tx = pad + `is` + 6 * u
        val tw =
            text(
                c,
                d.temp.toString() + "\u00b0",
                tx,
                h / 2f + 8 * u,
                22f,
                regular,
                1f,
                Paint.Align.LEFT,
            )
        val cx = tx + tw + 9 * u
        text(
            c,
            Weather.describe(ctx, d.code, d.day),
            cx,
            h / 2f - 2 * u,
            11.5f,
            semibold,
            1f,
            Paint.Align.LEFT,
        )
        text(
            c,
            (if (d.place!!.isEmpty()) "" else d.place!! + "  ") +
                I18n.resourceString(ctx, R.string.text_h) +
                d.max.toString() +
                "\u00b0 " +
                I18n.resourceString(ctx, R.string.text_l) +
                d.min.toString() +
                "\u00b0",
            cx,
            h / 2f + 12 * u,
            11.5f,
            medium,
            0.7f,
            Paint.Align.LEFT,
        )
    }

    private fun drawFull(c: Canvas?) {
        val ctx = getContext()
        val d = data
        val w = getWidth().toFloat()
        val pad = 20 * u
        val x0 = pad
        val x1 = w - pad
        val mid = w / 2f
        // Header
        text(
            c!!,
            if (d!!.place!!.isEmpty()) I18n.resourceString(ctx, R.string.text_my_location)
            else d.place,
            mid,
            pad + 14 * u,
            17f,
            semibold,
            1f,
            Paint.Align.CENTER,
        )
        text(
            c,
            d.temp.toString() + "\u00b0",
            mid + 5 * u,
            pad + 66 * u,
            54f,
            regular,
            1f,
            Paint.Align.CENTER,
        )
        text(
            c,
            Weather.describe(ctx, d.code, d.day),
            mid,
            pad + 86 * u,
            14.5f,
            medium,
            0.85f,
            Paint.Align.CENTER,
        )
        text(
            c,
            I18n.resourceString(ctx, R.string.text_h) +
                d.max.toString() +
                "\u00b0  " +
                I18n.resourceString(ctx, R.string.text_l) +
                d.min.toString() +
                "\u00b0",
            mid,
            pad + 104 * u,
            13.5f,
            medium,
            0.85f,
            Paint.Align.CENTER,
        )

        // Hourly
        var y = pad + 126 * u
        text(
            c,
            I18n.resourceString(ctx, R.string.text_hourly_forecast),
            x0,
            y,
            11.5f,
            semibold,
            0.55f,
            Paint.Align.LEFT,
        )
        text(
            c,
            I18n.resourceString(ctx, R.string.text_humidity) +
                d.humidity +
                (if (I18n.isTr(ctx)) "" else "%") +
                "  \u00b7  " +
                I18n.resourceString(ctx, R.string.text_wind) +
                d.wind +
                " " +
                d.windUnit,
            x1,
            y,
            11.5f,
            medium,
            0.55f,
            Paint.Align.RIGHT,
        )
        hairline(c, x0, x1, y + 8 * u)
        val hn = Math.min(6, d.hours.size)
        val hw = (x1 - x0) / Math.max(1, hn)
        for (i in 0 until hn) {
            val h = d.hours.get(i)
            val hx = x0 + hw * (i + 0.5f)
            text(
                c,
                h!!.label,
                hx,
                y + 27 * u,
                12f,
                semibold,
                if (i == 0) 1f else 0.8f,
                Paint.Align.CENTER,
            )
            icon(c, h.code, h.day, hx - 13 * u, y + 34 * u, 26 * u)
            text(
                c,
                h.temp.toString() + "\u00b0",
                hx,
                y + 79 * u,
                14f,
                semibold,
                1f,
                Paint.Align.CENTER,
            )
        }

        // 5-day list with range bars
        y += 102 * u
        text(
            c,
            I18n.resourceString(ctx, R.string.text_5_day_forecast),
            x0,
            y,
            11.5f,
            semibold,
            0.55f,
            Paint.Align.LEFT,
        )
        var lo = Integer.MAX_VALUE
        var hi = Integer.MIN_VALUE
        for (day in d.days) {
            lo = Math.min(lo, day!!.min)
            hi = Math.max(hi, day.max)
        }
        lo = Math.min(lo, d.temp)
        hi = Math.max(hi, d.temp)
        val span = Math.max(1, hi - lo).toFloat()
        val row = 32 * u
        val by0 = x0 + 150 * u
        val by1 = x1 - 40 * u
        val f = d.windUnit!!.contains("mp")
        for (i in 0 until Math.min(5, d.days.size)) {
            val day = d.days.get(i)
            val ry = y + 8 * u + row * i
            hairline(c, x0, x1, ry)
            val base = ry + row / 2f + 5 * u
            text(c, day!!.label, x0, base, 15f, semibold, 1f, Paint.Align.LEFT)
            val ix = x0 + 64 * u
            if (day.rain >= 20) {
                icon(c, day.code, true, ix, ry + 3 * u, 22 * u)
                text(
                    c,
                    day.rain.toString() + "%",
                    ix + 11 * u,
                    ry + row - 1 * u,
                    11.5f,
                    semibold,
                    1f,
                    Paint.Align.CENTER,
                    -0x9b3701,
                )
            } else {
                icon(c, day.code, true, ix - 1 * u, ry + 5 * u, 24 * u)
            }
            text(
                c,
                day.min.toString() + "\u00b0",
                by0 - 10 * u,
                base,
                15f,
                semibold,
                0.55f,
                Paint.Align.RIGHT,
            )
            text(c, day.max.toString() + "\u00b0", x1, base, 15f, semibold, 1f, Paint.Align.RIGHT)
            // Track, then this day's range coloured by temperature.
            val cy = ry + row / 2f
            val th = 5 * u
            bar.setShader(null)
            bar.setColor(0x33FFFFFF)
            r.set(by0, cy - th / 2, by1, cy + th / 2)
            c.drawRoundRect(r, th / 2, th / 2, bar)
            val a = by0 + (by1 - by0) * (day.min - lo) / span
            val b = by0 + (by1 - by0) * (day.max - lo) / span
            bar.setColor(-0x1) // opaque: the track's 20% alpha must not carry over to the range
            bar.setShader(
                LinearGradient(
                    a,
                    0f,
                    Math.max(b, a + 1),
                    0f,
                    tempColor(day.min, f),
                    tempColor(day.max, f),
                    Shader.TileMode.CLAMP,
                )
            )
            r.set(a, cy - th / 2, Math.max(b, a + th), cy + th / 2)
            c.drawRoundRect(r, th / 2, th / 2, bar)
            if (i == 0) { // current temperature on today's bar
                val nx = by0 + (by1 - by0) * (d.temp - lo) / span
                bar.setShader(null)
                bar.setColor(-0xe3e3e2)
                c.drawCircle(nx, cy, th * 0.95f, bar)
                bar.setColor(-0x1)
                c.drawCircle(nx, cy, th * 0.6f, bar)
            }
        }
        // Source and time of the last update.
        val `when` =
            android.text.format.DateFormat.getTimeFormat(getContext())!!.format(
                java.util.Date(d.fetchedAt)
            )
        text(
            c,
            Weather.sourceName(d.source!!) +
                "  \u00b7  " +
                I18n.resourceString(ctx, R.string.text_updated) +
                `when`,
            mid,
            getHeight() - 14 * u,
            11.5f,
            medium,
            0.5f,
            Paint.Align.CENTER,
        )
    }

    private fun icon(c: Canvas, code: Int, day: Boolean, x: Float, y: Float, size: Float) {
        val b = WeatherIcons.get(code, day, Math.round(size))
        c.drawBitmap(b!!, x, y, null)
    }

    private fun hairline(c: Canvas, x0: Float, x1: Float, y: Float) {
        p.setShader(null)
        p.setColor(0x33FFFFFF)
        p.setStrokeWidth(Math.max(1f, 0.8f * u))
        c.drawLine(x0, y, x1, y, p)
    }

    private fun text(
        c: Canvas,
        s: String?,
        x: Float,
        y: Float,
        size: Float,
        tf: android.graphics.Typeface?,
        alpha: Float,
        al: Paint.Align?,
        color: Int = -0x1,
    ): Float {
        p.setTypeface(tf)
        p.setTextSize(size * u)
        p.setTextAlign(al)
        p.setColor(color)
        p.setAlpha(Math.round(255 * alpha))
        c.drawText(s!!, x, y, p)
        return p.measureText(s)
    }

    companion object {
        val COMPACT_W = 214f
        val COMPACT_H = 52f
        val FULL_W = 380f
        val FULL_H = 456f

        /**
         * Apple Weather's palette: blue (cold) -> teal -> green -> yellow -> orange -> red (hot).
         */
        fun tempColor(t: Int, fahrenheit: Boolean): Int {
            val cdeg = if (fahrenheit) (t - 32) * 5f / 9f else t.toFloat()
            val at = floatArrayOf(-5f, 8f, 16f, 22f, 28f, 35f)
            val col = intArrayOf(-0xa16401, -0xa9291c, -0x702496, -0x828b6, -0x60d2, -0xa5c4)
            if (cdeg <= at[0]) return col[0]
            for (i in 1 until at.size) {
                if (cdeg <= at[i]) {
                    val k = (cdeg - at[i - 1]) / (at[i] - at[i - 1])
                    return mix(col[i - 1], col[i], k)
                }
            }
            return col[col.size - 1]
        }

        private fun mix(a: Int, b: Int, k: Float): Int {
            val r = (((a shr 16) and 255) * (1 - k) + ((b shr 16) and 255) * k).toInt()
            val g = (((a shr 8) and 255) * (1 - k) + ((b shr 8) and 255) * k).toInt()
            val bl = ((a and 255) * (1 - k) + (b and 255) * k).toInt()
            return -0x1000000 or (r shl 16) or (g shl 8) or bl
        }
    }
}
