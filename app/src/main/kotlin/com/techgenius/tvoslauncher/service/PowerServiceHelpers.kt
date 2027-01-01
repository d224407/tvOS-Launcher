package com.techgenius.tvoslauncher.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.hasWriteSecureSettings
import com.techgenius.tvoslauncher.present.BootReceiver
import java.util.ArrayList

internal fun PowerService.ensureHiddenApiPolicyForBinderDump() {
    if (LocalAdb.hasWriteSecureSettings(this)) {
        try {
            val cr = getContentResolver()
            Settings.Global.putInt(cr, "hidden_api_policy", 1)
            Settings.Global.putInt(cr, "hidden_api_policy_p_apps", 1)
            Settings.Global.putInt(cr, "hidden_api_policy_pre_p_apps", 1)
        } catch (ignored: Throwable) {}
    }
}

internal fun PowerService.setKeyFilteringEnabled(enable: Boolean) {
    if (keyFilterCurrentlyEnabled == enable) return
    try {
        val info = getServiceInfo()
        if (info != null) {
            if (enable) {
                info.flags =
                    info.flags or
                        (AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                            AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS)
            } else {
                info.flags =
                    info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
            }
            setServiceInfo(info)
            keyFilterCurrentlyEnabled = enable
        }
    } catch (ignored: Throwable) {}
}
