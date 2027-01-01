package com.techgenius.tvoslauncher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.LruCache
import com.techgenius.tvoslauncher.MainActivity

/** SF Symbols\u2013style line glyphs for Control Center, drawn in code (no image assets). */
object Glyphs {
    private val CACHE = LruCache<String?, Bitmap?>(160)

    fun get(name: String?, s: Int, color: Int): Bitmap? {
        var s = s
        if (s <= 0) s = 1
        val key = name + ':'.toString() + s + ':'.toString() + color
        synchronized(CACHE) {
            val cached = CACHE.get(key)
            if (cached != null && !cached.isRecycled()) {
                return cached
            }
        }
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.setColor(color)
        p.setStyle(Paint.Style.STROKE)
        p.setStrokeWidth(s * 0.085f)
        p.setStrokeCap(Paint.Cap.ROUND)
        p.setStrokeJoin(Paint.Join.ROUND)
        val m = s / 2f
        val r = RectF()
        val path = Path()
        when (name) {
            "power" -> {
                r.set(s * 0.18f, s * 0.2f, s * 0.82f, s * 0.84f)
                c.drawArc(r, -60f, 300f, false, p)
                c.drawLine(m, s * 0.1f, m, s * 0.48f, p)
            }
            "wifi" -> {
                for (i in 0..2) {
                    val rad = s * (0.16f + 0.15f * i)
                    r.set(m - rad, s * 0.78f - rad, m + rad, s * 0.78f + rad)
                    c.drawArc(r, -135f, 90f, false, p)
                }
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(m, s * 0.78f, s * 0.06f, p)
            }
            "ethernet" // three linked network nodes
            -> {
                p.setStrokeWidth(s * 0.075f)
                c.drawLine(m, s * 0.36f, m, s * 0.5f, p)
                c.drawLine(s * 0.27f, s * 0.5f, s * 0.73f, s * 0.5f, p)
                c.drawLine(s * 0.27f, s * 0.5f, s * 0.27f, s * 0.62f, p)
                c.drawLine(s * 0.73f, s * 0.5f, s * 0.73f, s * 0.62f, p)
                p.setStyle(Paint.Style.FILL)
                r.set(m - s * 0.12f, s * 0.14f, m + s * 0.12f, s * 0.36f)
                c.drawRoundRect(r, s * 0.04f, s * 0.04f, p)
                r.set(s * 0.15f, s * 0.62f, s * 0.39f, s * 0.84f)
                c.drawRoundRect(r, s * 0.04f, s * 0.04f, p)
                r.set(s * 0.61f, s * 0.62f, s * 0.85f, s * 0.84f)
                c.drawRoundRect(r, s * 0.04f, s * 0.04f, p)
            }
            "moon" -> {
                p.setStyle(Paint.Style.FILL)
                path.addCircle(m, m, s * 0.34f, Path.Direction.CW)
                val cut = Path()
                cut.addCircle(m + s * 0.2f, m - s * 0.14f, s * 0.3f, Path.Direction.CW)
                path.op(cut, Path.Op.DIFFERENCE)
                c.drawPath(path, p)
            }
            "audio" -> {
                for (i in 0..1) {
                    val rad = s * (0.2f + 0.16f * i)
                    r.set(m - rad, s * 0.5f - rad, m + rad, s * 0.5f + rad)
                    c.drawArc(r, 140f, 260f, false, p)
                }
                p.setStyle(Paint.Style.FILL)
                path.moveTo(m, s * 0.52f)
                path.lineTo(m + s * 0.2f, s * 0.86f)
                path.lineTo(m - s * 0.2f, s * 0.86f)
                path.close()
                c.drawPath(path, p)
            }
            "timer" -> {
                c.drawCircle(m, m, s * 0.34f, p)
                c.drawLine(m, m, m - s * 0.12f, m - s * 0.14f, p)
                c.drawLine(m, s * 0.16f, m, s * 0.24f, p)
            }
            "gamepad" -> {
                r.set(s * 0.08f, s * 0.3f, s * 0.92f, s * 0.74f)
                p.setStyle(Paint.Style.FILL)
                c.drawRoundRect(r, s * 0.2f, s * 0.2f, p)
                p.setColor(-0x1000000)
                p.setXfermode(
                    android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
                )
                p.setStyle(Paint.Style.STROKE)
                p.setStrokeWidth(s * 0.06f)
                c.drawLine(s * 0.24f, m + s * 0.02f, s * 0.38f, m + s * 0.02f, p)
                c.drawLine(s * 0.31f, m - s * 0.05f, s * 0.31f, m + s * 0.09f, p)
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(s * 0.66f, m - s * 0.03f, s * 0.035f, p)
                c.drawCircle(s * 0.74f, m + s * 0.06f, s * 0.035f, p)
                p.setXfermode(null)
            }
            "accessibility" -> {
                c.drawCircle(m, m, s * 0.38f, p)
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(m, s * 0.3f, s * 0.05f, p)
                p.setStyle(Paint.Style.STROKE)
                p.setStrokeWidth(s * 0.06f)
                c.drawLine(s * 0.32f, s * 0.42f, s * 0.68f, s * 0.42f, p)
                c.drawLine(m, s * 0.42f, m, s * 0.58f, p)
                c.drawLine(m, s * 0.58f, s * 0.4f, s * 0.74f, p)
                c.drawLine(m, s * 0.58f, s * 0.6f, s * 0.74f, p)
            }
            "gear" -> {
                p.setStyle(Paint.Style.FILL)
                MainActivity.drawGear(c, m, m, s * 0.3f, color, 0x00000000)
                val hole = Paint(Paint.ANTI_ALIAS_FLAG)
                hole.setXfermode(
                    android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
                )
                c.drawCircle(m, m, s * 0.13f, hole)
            }
            "input" // a screen with an arrow coming in from the left (Inputs)
            -> {
                r.set(s * 0.3f, s * 0.2f, s * 0.88f, s * 0.8f)
                path.moveTo(s * 0.3f, s * 0.36f)
                path.lineTo(s * 0.3f, s * 0.28f)
                path.quadTo(s * 0.3f, s * 0.2f, s * 0.38f, s * 0.2f)
                path.lineTo(s * 0.8f, s * 0.2f)
                path.quadTo(s * 0.88f, s * 0.2f, s * 0.88f, s * 0.28f)
                path.lineTo(s * 0.88f, s * 0.72f)
                path.quadTo(s * 0.88f, s * 0.8f, s * 0.8f, s * 0.8f)
                path.lineTo(s * 0.38f, s * 0.8f)
                path.quadTo(s * 0.3f, s * 0.8f, s * 0.3f, s * 0.72f)
                path.lineTo(s * 0.3f, s * 0.64f)
                c.drawPath(path, p)
                c.drawLine(s * 0.1f, m, s * 0.6f, m, p)
                c.drawLine(s * 0.47f, s * 0.37f, s * 0.6f, m, p)
                c.drawLine(s * 0.47f, s * 0.63f, s * 0.6f, m, p)
            }
            "antenna" // tuner: a mast with signal arcs
            -> {
                c.drawLine(m, s * 0.42f, m, s * 0.86f, p)
                c.drawLine(s * 0.36f, s * 0.86f, s * 0.64f, s * 0.86f, p)
                for (i in 0..1) {
                    val rad = s * (0.14f + 0.14f * i)
                    r.set(m - rad, s * 0.36f - rad, m + rad, s * 0.36f + rad)
                    c.drawArc(r, -150f, 120f, false, p)
                }
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(m, s * 0.36f, s * 0.06f, p)
            }
            "house" // Home
            -> {
                path.moveTo(s * 0.16f, s * 0.48f)
                path.lineTo(m, s * 0.16f)
                path.lineTo(s * 0.84f, s * 0.48f)
                c.drawPath(path, p)
                r.set(s * 0.26f, s * 0.42f, s * 0.74f, s * 0.84f)
                c.drawRoundRect(r, s * 0.04f, s * 0.04f, p)
                c.drawLine(m, s * 0.84f, m, s * 0.64f, p)
            }
            "shield" // Permissions
            -> {
                path.moveTo(m, s * 0.12f)
                path.lineTo(s * 0.8f, s * 0.26f)
                path.cubicTo(s * 0.8f, s * 0.58f, s * 0.68f, s * 0.78f, m, s * 0.9f)
                path.cubicTo(s * 0.32f, s * 0.78f, s * 0.2f, s * 0.58f, s * 0.2f, s * 0.26f)
                path.close()
                c.drawPath(path, p)
                c.drawLine(s * 0.38f, s * 0.5f, s * 0.47f, s * 0.6f, p)
                c.drawLine(s * 0.47f, s * 0.6f, s * 0.64f, s * 0.4f, p)
            }
            "shelf" // Top Shelf: a wide card above a row of small ones
            -> {
                r.set(s * 0.12f, s * 0.2f, s * 0.88f, s * 0.58f)
                c.drawRoundRect(r, s * 0.06f, s * 0.06f, p)
                p.setStyle(Paint.Style.FILL)
                for (i in 0..2) {
                    r.set(s * (0.12f + i * 0.27f), s * 0.68f, s * (0.34f + i * 0.27f), s * 0.82f)
                    c.drawRoundRect(r, s * 0.03f, s * 0.03f, p)
                }
            }
            "hdmi" -> { // HDMI port: wide top, tapered lower corners, contact strip
                path.moveTo(s * 0.12f, s * 0.34f)
                path.lineTo(s * 0.88f, s * 0.34f)
                path.lineTo(s * 0.88f, s * 0.52f)
                path.lineTo(s * 0.76f, s * 0.66f)
                path.lineTo(s * 0.24f, s * 0.66f)
                path.lineTo(s * 0.12f, s * 0.52f)
                path.close()
                c.drawPath(path, p)
                p.setStrokeWidth(s * 0.06f)
                c.drawLine(s * 0.3f, s * 0.47f, s * 0.7f, s * 0.47f, p)
            }
            "av" -> { // composite: three RCA jacks
                for (i in 0..2) {
                    val x = s * (0.22f + i * 0.28f)
                    c.drawCircle(x, m, s * 0.11f, p)
                    val dot = Paint(p)
                    dot.setStyle(Paint.Style.FILL)
                    c.drawCircle(x, m, s * 0.035f, dot)
                }
            }
            "component" -> { // component video: three jacks in a triangle
                val at =
                    arrayOf<FloatArray?>(
                        floatArrayOf(0.5f, 0.3f),
                        floatArrayOf(0.3f, 0.66f),
                        floatArrayOf(0.7f, 0.66f),
                    )
                for (q in at) {
                    c.drawCircle(s * q!![0], s * q[1], s * 0.12f, p)
                    val dot = Paint(p)
                    dot.setStyle(Paint.Style.FILL)
                    c.drawCircle(s * q[0], s * q[1], s * 0.035f, dot)
                }
            }
            "svideo" -> { // S-Video: round mini-DIN with four pins
                c.drawCircle(m, m, s * 0.32f, p)
                val dot = Paint(p)
                dot.setStyle(Paint.Style.FILL)
                val pins =
                    arrayOf<FloatArray?>(
                        floatArrayOf(0.38f, 0.42f),
                        floatArrayOf(0.62f, 0.42f),
                        floatArrayOf(0.36f, 0.6f),
                        floatArrayOf(0.64f, 0.6f),
                    )
                for (q in pins) c.drawCircle(s * q!![0], s * q[1], s * 0.04f, dot)
                r.set(s * 0.45f, s * 0.68f, s * 0.55f, s * 0.76f)
                c.drawRect(r, dot)
            }
            "vga" -> { // VGA / DVI: D-sub with rows of pins
                path.moveTo(s * 0.1f, s * 0.3f)
                path.lineTo(s * 0.9f, s * 0.3f)
                path.lineTo(s * 0.8f, s * 0.7f)
                path.lineTo(s * 0.2f, s * 0.7f)
                path.close()
                c.drawPath(path, p)
                val dot = Paint(p)
                dot.setStyle(Paint.Style.FILL)
                for (row in 0..1) {
                    for (i in 0 until 5 - row) {
                        c.drawCircle(
                            s * (0.3f + row * 0.05f + i * 0.1f),
                            s * (0.44f + row * 0.13f),
                            s * 0.025f,
                            dot,
                        )
                    }
                }
            }
            "displayport" -> { // DisplayPort: rectangle with one cut corner
                path.moveTo(s * 0.12f, s * 0.32f)
                path.lineTo(s * 0.88f, s * 0.32f)
                path.lineTo(s * 0.88f, s * 0.68f)
                path.lineTo(s * 0.26f, s * 0.68f)
                path.lineTo(s * 0.12f, s * 0.54f)
                path.close()
                c.drawPath(path, p)
                p.setStrokeWidth(s * 0.06f)
                c.drawLine(s * 0.32f, s * 0.5f, s * 0.72f, s * 0.5f, p)
            }
            "scart" -> { // SCART: wide connector with one slanted corner
                path.moveTo(s * 0.08f, s * 0.34f)
                path.lineTo(s * 0.92f, s * 0.34f)
                path.lineTo(s * 0.92f, s * 0.66f)
                path.lineTo(s * 0.2f, s * 0.66f)
                path.lineTo(s * 0.08f, s * 0.5f)
                path.close()
                c.drawPath(path, p)
                val dot = Paint(p)
                dot.setStyle(Paint.Style.FILL)
                for (i in 0..5) c.drawCircle(s * (0.28f + i * 0.11f), m, s * 0.025f, dot)
            }
            "usb" -> { // USB trident
                c.drawLine(m, s * 0.86f, m, s * 0.18f, p)
                val fill = Paint(p)
                fill.setStyle(Paint.Style.FILL)
                path.moveTo(m, s * 0.1f)
                path.lineTo(m - s * 0.08f, s * 0.22f)
                path.lineTo(m + s * 0.08f, s * 0.22f)
                path.close()
                c.drawPath(path, fill)
                c.drawCircle(m, s * 0.86f, s * 0.07f, fill)
                c.drawLine(m, s * 0.64f, s * 0.28f, s * 0.48f, p)
                c.drawLine(s * 0.28f, s * 0.48f, s * 0.28f, s * 0.38f, p)
                c.drawCircle(s * 0.28f, s * 0.33f, s * 0.055f, fill)
                c.drawLine(m, s * 0.54f, s * 0.72f, s * 0.4f, p)
                c.drawLine(s * 0.72f, s * 0.4f, s * 0.72f, s * 0.32f, p)
                r.set(s * 0.66f, s * 0.22f, s * 0.78f, s * 0.32f)
                c.drawRect(r, fill)
            }
            "memory" -> { // a memory chip with pins
                r.set(s * 0.22f, s * 0.28f, s * 0.78f, s * 0.72f)
                c.drawRoundRect(r, s * 0.06f, s * 0.06f, p)
                for (i in 0..3) {
                    val x = s * (0.3f + i * 0.13f)
                    c.drawLine(x, s * 0.16f, x, s * 0.28f, p)
                    c.drawLine(x, s * 0.72f, x, s * 0.84f, p)
                }
                val dot = Paint(p)
                dot.setStyle(Paint.Style.FILL)
                r.set(s * 0.36f, s * 0.42f, s * 0.5f, s * 0.58f)
                c.drawRect(r, dot)
            }
            "refresh" -> { // circular arrow
                r.set(s * 0.2f, s * 0.2f, s * 0.8f, s * 0.8f)
                c.drawArc(r, -60f, 300f, false, p)
                val ax = m + s.toFloat() * 0.3f * Math.cos(Math.toRadians(-60.0)).toFloat()
                val ay = m + s.toFloat() * 0.3f * Math.sin(Math.toRadians(-60.0)).toFloat()
                path.moveTo(ax - s * 0.16f, ay - s * 0.04f)
                path.lineTo(ax, ay)
                path.lineTo(ax - s * 0.02f, ay + s * 0.16f)
                c.drawPath(path, p)
            }
            "search" -> {
                c.drawCircle(s * 0.44f, s * 0.44f, s * 0.24f, p)
                c.drawLine(s * 0.62f, s * 0.62f, s * 0.82f, s * 0.82f, p)
            }
            "mic" // dictation: capsule on a stand
            -> {
                r.set(s * 0.37f, s * 0.14f, s * 0.63f, s * 0.56f)
                c.drawRoundRect(r, s * 0.13f, s * 0.13f, p)
                r.set(s * 0.25f, s * 0.30f, s * 0.75f, s * 0.70f)
                c.drawArc(r, 0f, 180f, false, p)
                c.drawLine(m, s * 0.70f, m, s * 0.86f, p)
                c.drawLine(s * 0.38f, s * 0.86f, s * 0.62f, s * 0.86f, p)
            }
            "present" // Presentation: screen with a play triangle
            -> {
                r.set(s * 0.1f, s * 0.2f, s * 0.9f, s * 0.74f)
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                c.drawLine(s * 0.36f, s * 0.86f, s * 0.64f, s * 0.86f, p)
                p.setStyle(Paint.Style.FILL)
                path.moveTo(s * 0.43f, s * 0.35f)
                path.lineTo(s * 0.62f, s * 0.47f)
                path.lineTo(s * 0.43f, s * 0.59f)
                path.close()
                c.drawPath(path, p)
            }
            "controls" // Control Center glyph: two toggles
            -> {
                p.setStrokeWidth(s * 0.07f)
                r.set(s * 0.14f, s * 0.2f, s * 0.86f, s * 0.44f)
                c.drawRoundRect(r, s * 0.12f, s * 0.12f, p)
                c.drawCircle(s * 0.66f, s * 0.32f, s * 0.05f, p)
                p.setStyle(Paint.Style.FILL)
                r.set(s * 0.14f, s * 0.56f, s * 0.86f, s * 0.8f)
                c.drawRoundRect(r, s * 0.12f, s * 0.12f, p)
                val knob = Paint(Paint.ANTI_ALIAS_FLAG)
                knob.setXfermode(
                    android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
                )
                c.drawCircle(s * 0.34f, s * 0.68f, s * 0.07f, knob)
            }
            "scene" // Landscape frame with mountain peaks and sun (Look and scenes)
            -> {
                r.set(s * 0.12f, s * 0.18f, s * 0.88f, s * 0.82f)
                c.drawRoundRect(r, s * 0.1f, s * 0.1f, p)
                c.drawCircle(s * 0.34f, s * 0.38f, s * 0.07f, p)
                path.moveTo(s * 0.16f, s * 0.78f)
                path.lineTo(s * 0.42f, s * 0.50f)
                path.lineTo(s * 0.58f, s * 0.66f)
                path.lineTo(s * 0.72f, s * 0.46f)
                path.lineTo(s * 0.86f, s * 0.78f)
                c.drawPath(path, p)
            }
            "globe" // Globe icon for Language
            -> {
                c.drawCircle(m, m, s * 0.36f, p)
                c.drawLine(s * 0.14f, m, s * 0.86f, m, p)
                r.set(s * 0.32f, s * 0.14f, s * 0.68f, s * 0.86f)
                c.drawOval(r, p)
            }
            "more" // Three horizontal dots (...) for More apps tile
            -> {
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(s * 0.25f, m, s * 0.08f, p)
                c.drawCircle(m, m, s * 0.08f, p)
                c.drawCircle(s * 0.75f, m, s * 0.08f, p)
            }
            "check_on" // Green circle check badge (#30D158) with white checkmark
            -> {
                p.setStyle(Paint.Style.FILL)
                p.setColor(-0xcf2ea8)
                c.drawCircle(m, m, s * 0.42f, p)
                p.setStyle(Paint.Style.STROKE)
                p.setColor(-0x1)
                p.setStrokeWidth(s * 0.10f)
                path.moveTo(s * 0.30f, s * 0.52f)
                path.lineTo(s * 0.44f, s * 0.66f)
                path.lineTo(s * 0.70f, s * 0.36f)
                c.drawPath(path, p)
            }
            "check_off" // Subtle empty circle when scene is unchecked
            -> {
                p.setStyle(Paint.Style.STROKE)
                p.setColor(0x6BFFFFFF)
                p.setStrokeWidth(s * 0.08f)
                c.drawCircle(m, m, s * 0.38f, p)
            }
            "check_off_dark" // Subtle empty dark circle when focused row is unchecked
            -> {
                p.setStyle(Paint.Style.STROKE)
                p.setColor(0x52000000)
                p.setStrokeWidth(s * 0.08f)
                c.drawCircle(m, m, s * 0.38f, p)
            }
            "check" // Plain stroke checkmark (.smark check in couch-tv)
            -> {
                p.setStrokeWidth(s * 0.10f)
                path.moveTo(s * 0.21f, s * 0.52f)
                path.lineTo(s * 0.40f, s * 0.71f)
                path.lineTo(s * 0.79f, s * 0.31f)
                c.drawPath(path, p)
            }
            "updown" // Up and down arrows when row is picked up (.smark updown in couch-tv)
            -> {
                p.setStrokeWidth(s * 0.09f)
                path.moveTo(s * 0.33f, s * 0.40f)
                path.lineTo(m, s * 0.23f)
                path.lineTo(s * 0.67f, s * 0.40f)
                path.moveTo(s * 0.33f, s * 0.60f)
                path.lineTo(m, s * 0.77f)
                path.lineTo(s * 0.67f, s * 0.60f)
                c.drawPath(path, p)
            }
            "chevron" // Right chevron
            -> {
                p.setStrokeWidth(s * 0.09f)
                path.moveTo(s * 0.40f, s * 0.25f)
                path.lineTo(s * 0.65f, m)
                path.lineTo(s * 0.40f, s * 0.75f)
                c.drawPath(path, p)
            }
            "pin" // Location map pin
            -> {
                p.setStrokeWidth(s * 0.075f)
                path.moveTo(m, s * 0.88f)
                path.cubicTo(s * 0.23f, s * 0.63f, s * 0.23f, s * 0.44f, s * 0.23f, s * 0.42f)
                r.set(s * 0.23f, s * 0.15f, s * 0.77f, s * 0.69f)
                path.arcTo(r, 180f, 180f, false)
                path.cubicTo(s * 0.77f, s * 0.44f, s * 0.77f, s * 0.63f, m, s * 0.88f)
                path.close()
                c.drawPath(path, p)
                c.drawCircle(m, s * 0.42f, s * 0.10f, p)
            }
            "cloud" // Weather cloud
            -> {
                p.setStrokeWidth(s * 0.075f)
                path.moveTo(s * 0.30f, s * 0.76f)
                path.lineTo(s * 0.72f, s * 0.76f)
                r.set(s * 0.56f, s * 0.46f, s * 0.86f, s * 0.76f)
                path.arcTo(r, 90f, -180f, false)
                r.set(s * 0.32f, s * 0.24f, s * 0.74f, s * 0.66f)
                path.arcTo(r, 15f, -185f, false)
                r.set(s * 0.14f, s * 0.44f, s * 0.46f, s * 0.76f)
                path.arcTo(r, 270f, -180f, false)
                path.close()
                c.drawPath(path, p)
            }
            "apps" // 2x2 rounded squares grid
            -> {
                p.setStrokeWidth(s * 0.075f)
                r.set(s * 0.15f, s * 0.15f, s * 0.44f, s * 0.44f)
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                r.set(s * 0.56f, s * 0.15f, s * 0.85f, s * 0.44f)
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                r.set(s * 0.15f, s * 0.56f, s * 0.44f, s * 0.85f)
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                r.set(s * 0.56f, s * 0.56f, s * 0.85f, s * 0.85f)
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
            }
            "person" // Person head and shoulders
            -> {
                p.setStrokeWidth(s * 0.075f)
                c.drawCircle(m, s * 0.35f, s * 0.16f, p)
                r.set(s * 0.19f, s * 0.58f, s * 0.81f, s * 1.12f)
                c.drawArc(r, 195f, 150f, false, p)
            }
            "bolt" // Quick buttons / lightning bolt
            -> {
                p.setStrokeWidth(s * 0.075f)
                path.moveTo(s * 0.54f, s * 0.12f)
                path.lineTo(s * 0.23f, s * 0.55f)
                path.lineTo(s * 0.47f, s * 0.55f)
                path.lineTo(s * 0.44f, s * 0.88f)
                path.lineTo(s * 0.77f, s * 0.44f)
                path.lineTo(s * 0.52f, s * 0.44f)
                path.close()
                c.drawPath(path, p)
            }
            "info" // Circle with "i"
            -> {
                p.setStrokeWidth(s * 0.075f)
                c.drawCircle(m, m, s * 0.36f, p)
                c.drawLine(m, s * 0.46f, m, s * 0.69f, p)
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(m, s * 0.32f, s * 0.045f, p)
            }
            "update" // Circle with downward arrow (Updates)
            -> {
                p.setStrokeWidth(s * 0.075f)
                c.drawCircle(m, m, s * 0.36f, p)
                c.drawLine(m, s * 0.30f, m, s * 0.66f, p)
                path.moveTo(s * 0.36f, s * 0.52f)
                path.lineTo(m, s * 0.68f)
                path.lineTo(s * 0.64f, s * 0.52f)
                c.drawPath(path, p)
            }
            "sliders" // Horizontal sliders for Home settings popup
            -> {
                p.setStrokeWidth(s * 0.075f)
                c.drawLine(s * 0.16f, s * 0.30f, s * 0.54f, s * 0.30f, p)
                c.drawLine(s * 0.72f, s * 0.30f, s * 0.84f, s * 0.30f, p)
                c.drawCircle(s * 0.63f, s * 0.30f, s * 0.085f, p)
                c.drawLine(s * 0.16f, s * 0.70f, s * 0.28f, s * 0.70f, p)
                c.drawLine(s * 0.46f, s * 0.70f, s * 0.84f, s * 0.70f, p)
                c.drawCircle(s * 0.37f, s * 0.70f, s * 0.085f, p)
            }
            "bluetooth" // Classic Bluetooth rune
            -> {
                p.setStrokeWidth(s * 0.08f)
                path.moveTo(s * 0.30f, s * 0.32f)
                path.lineTo(s * 0.70f, s * 0.68f)
                path.lineTo(m, s * 0.86f)
                path.lineTo(m, s * 0.14f)
                path.lineTo(s * 0.70f, s * 0.32f)
                path.lineTo(s * 0.30f, s * 0.68f)
                c.drawPath(path, p)
            }
            "ambient" // Google Ambient Mode / Screensaver (sparkles / stars)
            -> {
                p.setStyle(Paint.Style.FILL)
                // Main 4-point star
                val sx = s * 0.44f
                val sy = s * 0.52f
                val sr = s * 0.30f
                val si = s * 0.08f
                path.moveTo(sx, sy - sr)
                path.quadTo(sx, sy, sx + sr, sy)
                path.quadTo(sx, sy, sx, sy + sr)
                path.quadTo(sx, sy, sx - sr, sy)
                path.quadTo(sx, sy, sx, sy - sr)
                path.close()
                c.drawPath(path, p)
                // Small top-right 4-point star
                val star2 = Path()
                val sx2 = s * 0.74f
                val sy2 = s * 0.26f
                val sr2 = s * 0.14f
                star2.moveTo(sx2, sy2 - sr2)
                star2.quadTo(sx2, sy2, sx2 + sr2, sy2)
                star2.quadTo(sx2, sy2, sx2, sy2 + sr2)
                star2.quadTo(sx2, sy2, sx2 - sr2, sy2)
                star2.quadTo(sx2, sy2, sx2, sy2 - sr2)
                star2.close()
                c.drawPath(star2, p)
            }
            "remote" // TV Remote / Button Mapper icon
            -> {
                p.setStrokeWidth(s * 0.075f)
                r.set(s * 0.28f, s * 0.10f, s * 0.72f, s * 0.90f)
                c.drawRoundRect(r, s * 0.14f, s * 0.14f, p)
                c.drawCircle(m, s * 0.42f, s * 0.12f, p)
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(m, s * 0.22f, s * 0.04f, p)
                c.drawCircle(s * 0.41f, s * 0.66f, s * 0.035f, p)
                c.drawCircle(s * 0.59f, s * 0.66f, s * 0.035f, p)
                c.drawCircle(s * 0.41f, s * 0.77f, s * 0.035f, p)
                c.drawCircle(s * 0.59f, s * 0.77f, s * 0.035f, p)
            }
            "trash" -> { // Trash / Delete icon (matches ic_delete.xml in tvOS_2.0.3)
                p.setStyle(Paint.Style.FILL)
                val u = s / 24f
                // Body: M6,7 h12 v12 c0,1.1 -0.9,2 -2,2 H8 c-1.1,0 -2,-0.9 -2,-2 Z
                r.set(6f * u, 7f * u, 18f * u, 21f * u)
                c.drawRoundRect(r, 2f * u, 2f * u, p)
                c.drawRect(6f * u, 7f * u, 18f * u, 10f * u, p)
                // Lid: M19,4h-3.5l-1,-1h-5l-1,1H5v2h14V4z
                path.moveTo(19f * u, 4f * u)
                path.lineTo(15.5f * u, 4f * u)
                path.lineTo(14.5f * u, 3f * u)
                path.lineTo(9.5f * u, 3f * u)
                path.lineTo(8.5f * u, 4f * u)
                path.lineTo(5f * u, 4f * u)
                path.lineTo(5f * u, 6f * u)
                path.lineTo(19f * u, 6f * u)
                path.close()
                c.drawPath(path, p)
            }
            "recents" -> { // App Switcher / Recent Apps 3 cards icon (matches ic_recents.xml)
                p.setStyle(Paint.Style.FILL)
                val u = s / 24f
                r.set(3f * u, 5f * u, 7f * u, 19f * u)
                c.drawRoundRect(r, 1.2f * u, 1.2f * u, p)
                r.set(9f * u, 3f * u, 15f * u, 21f * u)
                c.drawRoundRect(r, 1.5f * u, 1.5f * u, p)
                r.set(17f * u, 5f * u, 21f * u, 19f * u)
                c.drawRoundRect(r, 1.2f * u, 1.2f * u, p)
            }
            "bell" -> { // Notification bell silhouette
                val u = s / 24f
                p.setStyle(Paint.Style.STROKE)
                p.setStrokeWidth(Math.max(1.5f, 1.75f * u))
                p.setStrokeCap(Paint.Cap.ROUND)
                p.setStrokeJoin(Paint.Join.ROUND)
                val bellPath = android.graphics.Path()
                bellPath.moveTo(18f * u, 8.5f * u)
                bellPath.cubicTo(18f * u, 5.1f * u, 15.3f * u, 2.8f * u, 12f * u, 2.8f * u)
                bellPath.cubicTo(8.7f * u, 2.8f * u, 6f * u, 5.1f * u, 6f * u, 8.5f * u)
                bellPath.cubicTo(6f * u, 13.8f * u, 4f * u, 16.2f * u, 3.3f * u, 17.1f * u)
                bellPath.lineTo(20.7f * u, 17.1f * u)
                bellPath.cubicTo(20f * u, 16.2f * u, 18f * u, 13.8f * u, 18f * u, 8.5f * u)
                bellPath.close()
                c.drawPath(bellPath, p)
                r.set(9.7f * u, 17.5f * u, 14.3f * u, 21.5f * u)
                c.drawArc(r, 0f, 180f, false, p)
            }
            "music" -> { // Beamed double musical note
                val u = s / 24f
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(7.5f * u, 17.2f * u, 2.8f * u, p)
                c.drawCircle(16.5f * u, 15.2f * u, 2.8f * u, p)
                p.setStyle(Paint.Style.STROKE)
                p.setStrokeWidth(Math.max(1.6f, 2.1f * u))
                p.setStrokeCap(Paint.Cap.ROUND)
                c.drawLine(9.5f * u, 17.0f * u, 9.5f * u, 5.5f * u, p)
                c.drawLine(18.5f * u, 15.0f * u, 18.5f * u, 3.8f * u, p)
                p.setStrokeWidth(Math.max(2.0f, 3.0f * u))
                c.drawLine(9.5f * u, 5.5f * u, 18.5f * u, 3.8f * u, p)
            }
            "media_play" -> { // Filled play triangle
                val u = s / 24f
                p.setStyle(Paint.Style.FILL)
                p.setStrokeJoin(Paint.Join.ROUND)
                val playPath = android.graphics.Path()
                playPath.moveTo(7.2f * u, 4.8f * u)
                playPath.lineTo(19.2f * u, 12.0f * u)
                playPath.lineTo(7.2f * u, 19.2f * u)
                playPath.close()
                c.drawPath(playPath, p)
            }
            "media_pause" -> { // Two rounded vertical bars
                val u = s / 24f
                p.setStyle(Paint.Style.FILL)
                r.set(6.5f * u, 5.0f * u, 10.2f * u, 19.0f * u)
                c.drawRoundRect(r, 1.4f * u, 1.4f * u, p)
                r.set(13.8f * u, 5.0f * u, 17.5f * u, 19.0f * u)
                c.drawRoundRect(r, 1.4f * u, 1.4f * u, p)
            }
            "media_prev" -> { // Skip-previous bar + left triangle
                val u = s / 24f
                p.setStyle(Paint.Style.FILL)
                r.set(5.0f * u, 5.8f * u, 7.5f * u, 18.2f * u)
                c.drawRoundRect(r, 1.1f * u, 1.1f * u, p)
                val prevPath = android.graphics.Path()
                prevPath.moveTo(18.5f * u, 5.8f * u)
                prevPath.lineTo(9.0f * u, 12.0f * u)
                prevPath.lineTo(18.5f * u, 18.2f * u)
                prevPath.close()
                c.drawPath(prevPath, p)
            }
            "media_next" -> { // Skip-next right triangle + bar
                val u = s / 24f
                p.setStyle(Paint.Style.FILL)
                val nextPath = android.graphics.Path()
                nextPath.moveTo(5.5f * u, 5.8f * u)
                nextPath.lineTo(15.0f * u, 12.0f * u)
                nextPath.lineTo(5.5f * u, 18.2f * u)
                nextPath.close()
                c.drawPath(nextPath, p)
                r.set(16.5f * u, 5.8f * u, 19.0f * u, 18.2f * u)
                c.drawRoundRect(r, 1.1f * u, 1.1f * u, p)
            }
            "lock" -> { // Apple-style padlock
                val u = s / 24f
                p.setStyle(Paint.Style.STROKE)
                p.setStrokeWidth(Math.max(1.6f, 2.0f * u))
                p.setStrokeCap(Paint.Cap.ROUND)
                r.set(7.5f * u, 3.2f * u, 16.5f * u, 12.2f * u)
                c.drawArc(r, 180f, 180f, false, p)
                c.drawLine(7.5f * u, 7.7f * u, 7.5f * u, 10.6f * u, p)
                c.drawLine(16.5f * u, 7.7f * u, 16.5f * u, 10.6f * u, p)
                p.setStyle(Paint.Style.FILL)
                r.set(5.2f * u, 10.2f * u, 18.8f * u, 20.8f * u)
                c.drawRoundRect(r, 2.6f * u, 2.6f * u, p)
            }
            else -> {}
        }
        synchronized(CACHE) { CACHE.put(key, b) }
        return b
    }
}
