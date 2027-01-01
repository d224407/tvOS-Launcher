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

internal fun ControlPanelOverlay.buildOverlayPopupRow(
    c: Context?,
    u: Float,
    label: String?,
    onClick: Runnable?,
): View {
    val tv = TextView(c)
    tv.setText(label)
    tv.setTextColor(-0x140b0b0a)
    tv.setTypeface(Ui.font(c, "medium"))
    Ui.textSize(tv, 13.5f)
    tv.setPadding(dp(u, 14f), dp(u, 11f), dp(u, 14f), dp(u, 11f))
    tv.setFocusable(true)
    tv.setClickable(true)
    val rbg = GradientDrawable()
    rbg.setCornerRadius(dp(u, 11f).toFloat())
    rbg.setColor(0x00FFFFFF)
    tv.setBackground(rbg)
    tv.setOnFocusChangeListener({ v, has ->
        rbg.setColor(if (has) -0xb0b0a else 0x00FFFFFF)
        tv.setTextColor(if (has) -0xeeeeec else -0x140b0b0a)
    })
    tv.setOnClickListener({ v -> onClick!!.run() })
    val lp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    lp.topMargin = dp(u, 4f)
    tv.setLayoutParams(lp)
    return tv
}
