package com.techgenius.tvoslauncher.controlpanel

import android.app.ActivityManager
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList

internal fun ControlPanelOverlay.moveFocusInOverlay(c: Context?, keyCode: Int) {
    if (activeCells == null || activeCells.isEmpty()) return
    var cur: View? = null
    for (v in activeCells) {
        if (v!!.isFocused()) {
            cur = v
            break
        }
    }
    if (cur == null) {
        activeCells.get(0)!!.requestFocus()
        return
    }
    val a = IntArray(2)
    cur.getLocationOnScreen(a)
    val ax = a[0] + cur.getWidth() / 2f
    val ay = a[1] + cur.getHeight() / 2f
    var best: View? = null
    var bestScore = java.lang.Float.MAX_VALUE
    for (v in activeCells) {
        if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
        val b = IntArray(2)
        v.getLocationOnScreen(b)
        val dx = b[0] + v.getWidth() / 2f - ax
        val dy = b[1] + v.getHeight() / 2f - ay
        val main: Float
        val cross: Float
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                main = -dx
                cross = dy
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                main = dx
                cross = dy
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                main = -dy
                cross = dx
            }
            else -> {
                main = dy
                cross = dx
            }
        }
        if (main <= 8) continue
        val score = main + Math.abs(cross) * 2.2f
        if (score < bestScore) {
            bestScore = score
            best = v
        }
    }
    if (best == null && keyCode == KeyEvent.KEYCODE_DPAD_UP) {
        best = findBottomRowClosest(activeCells, cur, ax, dp(Ui.unit(c), 24f).toFloat())
    }
    best = redirectMediaEntry(cur, best)
    if (best != null) best.requestFocus()
}

internal fun ControlPanelOverlay.moveFocusInCellList(cellList: List<View?>?, keyCode: Int) {
    if (cellList == null || cellList.isEmpty()) return
    var cur: View? = null
    for (v in cellList) {
        if (v!!.isFocused()) {
            cur = v
            break
        }
    }
    if (cur == null) {
        cellList.get(0)!!.requestFocus()
        return
    }
    val a = IntArray(2)
    cur.getLocationOnScreen(a)
    val ax = a[0] + cur.getWidth() * cur.getScaleX() / 2f
    val ay = a[1] + cur.getHeight() * cur.getScaleY() / 2f
    val curH = cur.getHeight() * cur.getScaleY()
    val horiz =
        (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)

    if (horiz) {
        val goLeft = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT)
        var sameRowBest: View? = null
        var bestDx = java.lang.Float.MAX_VALUE
        for (v in cellList) {
            if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
            val b = IntArray(2)
            v.getLocationOnScreen(b)
            val bx = b[0] + v.getWidth() * v.getScaleX() / 2f
            val by = b[1] + v.getHeight() * v.getScaleY() / 2f
            val vh = v.getHeight() * v.getScaleY()
            if (Math.abs(by - ay) >= Math.max(curH, vh) * 0.55f) continue
            val dx = if (goLeft) (ax - bx) else (bx - ax)
            if (dx > 8f && dx < bestDx) {
                bestDx = dx
                sameRowBest = v
            }
        }
        if (sameRowBest != null) {
            sameRowBest.requestFocus()
        }
        return
    }

    var best: View? = null
    var bestScore = java.lang.Float.MAX_VALUE
    for (v in cellList) {
        if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
        val b = IntArray(2)
        v.getLocationOnScreen(b)
        val dx = b[0] + v.getWidth() * v.getScaleX() / 2f - ax
        val dy = b[1] + v.getHeight() * v.getScaleY() / 2f - ay
        val main = if ((keyCode == KeyEvent.KEYCODE_DPAD_UP)) -dy else dy
        if (main <= 8f) continue
        val score = main + Math.abs(dx) * 2.2f
        if (score < bestScore) {
            bestScore = score
            best = v
        }
    }
    if (best != null) best.requestFocus()
}
