package com.techgenius.tvoslauncher.present

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import io.nayuki.qrcodegen.QrCode

/** QR bitmap for the admin URL (replaces ZXing; uses the vendored Nayuki generator, MIT). */
object Qr {

    fun bitmap(text: String?, size: Int): Bitmap? {
        val qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM)
        val n = qr.size
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        val p = Paint()
        p.setColor(Color.BLACK)
        val cell = size / n.toFloat()
        for (y in 0 until n) {
            for (x in 0 until n) {
                if (qr.getModule(x, y))
                    c.drawRect(x * cell, y * cell, (x + 1) * cell + 0.5f, (y + 1) * cell + 0.5f, p)
            }
        }
        return b
    }
}
