package com.techgenius.tvoslauncher.adb

import android.content.Context
import android.provider.Settings
import android.util.Base64
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.adb.LocalAdb.Callback
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.service.syncVolumeHoldFix
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.ArrayList
import java.util.Collections
import javax.crypto.Cipher

internal fun LocalAdb.shouldAutoRepairAccessibility(c: Context?): Boolean {
    if (c == null || isIntentionalRevokeActive(c)) return false
    return isKeepAliveEnabled(c)
}

internal fun LocalAdb.onAccessibilityServiceConnected() {
    serviceReconnectAttempts = 0
    if (serviceCheckScheduled) {
        KEEP_ALIVE_HANDLER.removeCallbacks(CHECK_DISCONNECTED_SERVICE)
        serviceCheckScheduled = false
    }
}

internal fun LocalAdb.registerAccessibilityObserverIfNeeded(appCtx: Context?) {
    if (appCtx == null || accSettingsObserver != null) return
    try {
        accSettingsObserver =
            object : android.database.ContentObserver(KEEP_ALIVE_HANDLER) {
                public override fun onChange(selfChange: Boolean) {
                    if (
                        keepAliveAppCtx == null ||
                            !shouldAutoRepairAccessibility(keepAliveAppCtx)
                    )
                        return
                    if (serviceReconnectInProgress) return
                    if (
                        (!ButtonMapper.isServiceEnabled(keepAliveAppCtx) ||
                            hasConflictingAccessibilityService(keepAliveAppCtx))
                    ) {
                        KEEP_ALIVE_HANDLER.postDelayed(
                            {
                                if (
                                    keepAliveAppCtx != null &&
                                        shouldAutoRepairAccessibility(keepAliveAppCtx)
                                ) {
                                    checkAndRepairPermissionsIfNeeded(keepAliveAppCtx, true)
                                }
                            },
                            900L,
                        )
                    }
                }
            }
        val cr = appCtx.getContentResolver()
        cr!!.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            false,
            accSettingsObserver!!,
        )
        cr.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED),
            false,
            accSettingsObserver!!,
        )
    } catch (ignored: Throwable) {}
}

internal fun LocalAdb.scheduleKeepAliveRepair(c: Context?, delayMs: Long) {
    if (c == null) return
    val appCtx = c.getApplicationContext()
    keepAliveAppCtx = appCtx
    registerAccessibilityObserverIfNeeded(appCtx)
    if (!shouldAutoRepairAccessibility(appCtx)) return
    KEEP_ALIVE_HANDLER.postDelayed(
        { checkAndRepairPermissionsIfNeeded(appCtx, true) },
        Math.max(1_000L, delayMs),
    )
}

/**
 * Checks whether a known conflicting firmware AccessibilityService (such as Wanbo's
 * `com.sdt.projector.observer/com.sdt.hdmi.MyAccessibilityService`, which swallows all D-Pad,
 * OK, and Back key events in its `onKeyEvent`) is currently enabled alongside ours.
 */
internal fun LocalAdb.hasConflictingAccessibilityService(c: Context?): Boolean {
    if (c == null) return false
    try {
        val existingAcc =
            Settings.Secure.getString(
                c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            )
        if (
            (existingAcc != null &&
                ((existingAcc.contains("com.sdt.hdmi.MyAccessibilityService") ||
                    existingAcc.contains("com.sdt.projector.observer"))))
        ) {
            return true
        }
    } catch (ignored: Throwable) {}

    return false
}

internal fun LocalAdb.buildCleanAccessibilityServicesList(c: Context, existingAcc: String?): String {
    val pkg = c.getPackageName()
    val ourAcc = pkg + "/" + PowerService::class.java.getName()
    val ourShort = pkg!! + "/.PowerService"
    val sb = StringBuilder()
    if (
        existingAcc != null &&
            !existingAcc.trim({ it <= ' ' }).isEmpty() &&
            !"null".equals(existingAcc.trim({ it <= ' ' }), ignoreCase = true)
    ) {
        for (part in
            existingAcc.split((":").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
            val trimmed = if (part == null) "" else part.trim({ it <= ' ' })
            if (trimmed.isEmpty() || "null".equals(trimmed, ignoreCase = true)) continue
            if (trimmed == ourAcc || trimmed == ourShort) continue
            // Exclude Wanbo HDMI observer accessibility service which intercepts & drops all
            // remote keys
            if (
                (trimmed.contains("com.sdt.hdmi.MyAccessibilityService") ||
                    trimmed.contains("com.sdt.projector.observer"))
            ) {
                continue
            }
            if (sb.length > 0) sb.append(':')
            sb.append(trimmed)
        }
    }
    if (sb.length > 0) sb.append(':')
    sb.append(ourAcc)
    return sb.toString()
}

/**
 * Restores the Accessibility Service (and Notification Listener if supported) directly
 * in-process using WRITE_SECURE_SETTINGS (ServiceRepair / GuardKeep style), without needing ADB
 * or port 5555!
 */
internal fun LocalAdb.repairPermissionsViaSecureSettings(c: Context?): Boolean {
    if (c == null || !hasWriteSecureSettings(c)) return false
    try {
        val cr = c.getContentResolver()
        val existingAcc =
            Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val newAcc = buildCleanAccessibilityServicesList(c, existingAcc)
        Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, newAcc)
        Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        try {
            Settings.Global.putInt(cr, "hidden_api_policy", 1)
            Settings.Global.putInt(cr, "hidden_api_policy_p_apps", 1)
            Settings.Global.putInt(cr, "hidden_api_policy_pre_p_apps", 1)
        } catch (ignored: Throwable) {}

        // Also restore NotificationListener in-process (even on low-RAM TVs where
        // ro.config.low_ram=true,
        // setting enabled_notification_listeners allows MediaSessionManager.getActiveSessions
        // to work!)
        try {
            if (!MediaWatchService.granted(c)) {
                val pkg = c.getPackageName()
                val ourNotif = pkg + "/" + MediaWatchService::class.java.getName()
                val curNotif = Settings.Secure.getString(cr, "enabled_notification_listeners")
                if (
                    curNotif == null ||
                        curNotif.trim({ it <= ' ' }).isEmpty() ||
                        "null".equals(curNotif.trim({ it <= ' ' }), ignoreCase = true)
                ) {
                    Settings.Secure.putString(cr, "enabled_notification_listeners", ourNotif)
                } else if (!curNotif.contains(ourNotif)) {
                    Settings.Secure.putString(
                        cr,
                        "enabled_notification_listeners",
                        curNotif + ":" + ourNotif,
                    )
                }
            }
            MediaWatchService.ensureSessionTracking(c)
        } catch (ignored: Throwable) {}

        return true
    } catch (t: Throwable) {
        return false
    }
}

/**
 * Lightweight, zero-allocation permission status check for background Keep Alive /
 * ServiceRepair.
 */
internal fun LocalAdb.needsPermissionRepair(c: Context?): Boolean {
    if (c == null || isIntentionalRevokeActive(c)) return false
    if (!ButtonMapper.isServiceEnabled(c) || hasConflictingAccessibilityService(c)) {
        return true
    }
    return false
}

internal fun LocalAdb.reconnectDisconnectedService(c: Context?) {
    if (
        (!shouldAutoRepairAccessibility(c) ||
            setupGrantInProgress ||
            serviceReconnectInProgress ||
            PowerService.instance != null ||
            !ButtonMapper.isServiceEnabled(c))
    )
        return
    val cr = c!!.getContentResolver()
    val ourService = android.content.ComponentName(c, PowerService::class.java)
    try {
        val existing =
            Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val remaining = StringBuilder()
        var found = false
        if (existing != null) {
            for (part in
                existing
                    .split((":").toRegex())
                    .dropLastWhile({ it.isEmpty() })
                    .toTypedArray()) {
                val entry = part.trim({ it <= ' ' })
                if (entry.isEmpty()) continue
                if (ourService == android.content.ComponentName.unflattenFromString(entry)) {
                    found = true
                } else {
                    if (remaining.length > 0) remaining.append(':')
                    remaining.append(entry)
                }
            }
        }
        if (!found) return
        if (
            !c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
                .edit()!!
                .putBoolean("accessibility_reconnect_pending", true)!!
                .commit()
        ) {
            android.util.Log.e("tvOSLauncher", "Cannot persist accessibility reconnect state")
            return
        }
        serviceReconnectInProgress = true
        if (
            !Settings.Secure.putString(
                cr,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                remaining.toString(),
            )
        ) {
            serviceReconnectInProgress = false
            clearPendingServiceReconnect(c)
            android.util.Log.w(
                "tvOSLauncher",
                "Failed to disconnect accessibility service for recovery",
            )
            return
        }
        android.util.Log.w("tvOSLauncher", "Reconnecting unbound accessibility service")
        KEEP_ALIVE_HANDLER.postDelayed(
            {
                try {
                    restoreInterruptedServiceReconnect(c)
                } finally {
                    serviceReconnectInProgress = false
                }
            },
            1_000L,
        )
    } catch (e: RuntimeException) {
        serviceReconnectInProgress = false
        android.util.Log.e("tvOSLauncher", "Failed to reconnect accessibility service", e)
        restoreInterruptedServiceReconnect(c)
    }
}

internal fun LocalAdb.clearPendingServiceReconnect(c: Context) {
    if (
        !c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
            .edit()!!
            .remove("accessibility_reconnect_pending")!!
            .commit()
    ) {
        android.util.Log.e("tvOSLauncher", "Cannot clear accessibility reconnect state")
    }
}

internal fun LocalAdb.restoreInterruptedServiceReconnect(c: Context) {
    if (
        !c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!.getBoolean(
            "accessibility_reconnect_pending",
            false,
        )
    )
        return
    if (isIntentionalRevokeActive(c)) {
        clearPendingServiceReconnect(c)
        return
    }
    try {
        val cr = c.getContentResolver()
        val ourService = android.content.ComponentName(c, PowerService::class.java)
        val current =
            Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val restored = StringBuilder()
        var alreadyPresent = false
        if (current != null) {
            for (part in
                current.split((":").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
                val entry = part.trim({ it <= ' ' })
                if (entry.isEmpty()) continue
                if (ourService == android.content.ComponentName.unflattenFromString(entry)) {
                    alreadyPresent = true
                }
                if (restored.length > 0) restored.append(':')
                restored.append(entry)
            }
        }
        if (!alreadyPresent) {
            if (restored.length > 0) restored.append(':')
            restored.append(ourService.flattenToString())
            if (
                !Settings.Secure.putString(
                    cr,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    restored.toString(),
                )
            ) {
                android.util.Log.e(
                    "tvOSLauncher",
                    "Failed to restore accessibility service after reconnect",
                )
                return
            }
        }
        if (!Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)) {
            android.util.Log.e("tvOSLauncher", "Failed to enable accessibility after reconnect")
            return
        }
        clearPendingServiceReconnect(c)
    } catch (e: RuntimeException) {
        android.util.Log.e(
            "tvOSLauncher",
            "Failed to restore accessibility service after reconnect",
            e,
        )
    }
}

internal fun LocalAdb.checkAndRepairPermissionsIfNeeded(c: Context?, forceNow: Boolean) {
    if (c == null) return
    val appCtx = c.getApplicationContext()
    keepAliveAppCtx = appCtx
    if (isIntentionalRevokeActive(appCtx) || setupGrantInProgress || serviceReconnectInProgress)
        return
    if (!forceNow && !shouldAutoRepairAccessibility(appCtx)) return
    if (!needsPermissionRepair(appCtx)) {
        if (PowerService.instance != null) {
            serviceReconnectAttempts = 0
        } else if (shouldAutoRepairAccessibility(appCtx) && !serviceCheckScheduled) {
            serviceCheckScheduled = true
            KEEP_ALIVE_HANDLER.postDelayed(CHECK_DISCONNECTED_SERVICE, SERVICE_CONNECT_GRACE_MS)
        }
        return
    }
    // 1. First try in-process ServiceRepair via WRITE_SECURE_SETTINGS (instant, no network ADB
    // needed!)
    if (hasWriteSecureSettings(appCtx)) {
        if (repairPermissionsViaSecureSettings(appCtx)) {
            return
        }
    }
    // 2. If Secure Mode is selected, never connect to ADB port in the background even if ADB is
    // enabled on the TV
    if (getAdbMode(appCtx) == ADB_MODE_SECURE_CLOSE) {
        return
    }
    // 3. Fallback to Local ADB in Persistent ADB Mode only if Keep Alive (or forceNow) is
    // active and already paired
    if (!isPaired(appCtx)) return
    if (!forceNow && !isKeepAliveEnabled(appCtx)) return
    if (repairInProgress) return
    val now = android.os.SystemClock.uptimeMillis()
    if (
        !forceNow &&
            lastRepairAttemptMs > 0L &&
            (now - lastRepairAttemptMs) < REPAIR_COOLDOWN_MS
    ) {
        return
    }
    repairInProgress = true
    lastRepairAttemptMs = now
    repairAccessibilityOnly(appCtx, { success, msg -> repairInProgress = false })
}

internal fun LocalAdb.repairAccessibilityOnly(c: Context?, cb: Callback?) {
    if (hasWriteSecureSettings(c) && repairPermissionsViaSecureSettings(c)) {
        if (cb != null) cb.onResult(true, "SECURE_SETTINGS")
        return
    }
    if (setupGrantInProgress || !isPaired(c)) {
        if (cb != null) cb.onResult(false, "NOT_PAIRED")
        return
    }
    Thread(
            {
                val pkg = c!!.getPackageName()
                var existingAcc: String? = ""
                try {
                    existingAcc =
                        Settings.Secure.getString(
                            c.getContentResolver(),
                            "enabled_accessibility_services",
                        )
                } catch (ignored: Exception) {}

                val newAcc = buildCleanAccessibilityServicesList(c, existingAcc)
                val script =
                    ("pm grant " +
                        pkg +
                        " android.permission.WRITE_SECURE_SETTINGS 2>/dev/null; " +
                        "appops set " +
                        pkg +
                        " ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null; " +
                        "settings put secure enabled_accessibility_services '" +
                        newAcc +
                        "'; " +
                        "settings put secure accessibility_enabled 1")
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(c, h, 600)
                    if (port <= 0) continue
                    try {
                        runShellCommand(c, h, port, script)
                        portReachable = true
                        setPaired(c, true)
                        if (cb != null) cb.onResult(true, null)
                        return@Thread
                    } catch (ignored: Exception) {}
                }
                if (cb != null) cb.onResult(false, "PORT_CLOSED")
            },
            "local-adb-acc",
        )
        .start()
}

internal fun LocalAdb.hasDumpPermission(c: Context?): Boolean {
    if (c == null) return false
    try {
        return (c.checkSelfPermission(android.Manifest.permission.DUMP) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED)
    } catch (t: Throwable) {
        return false
    }
}

internal fun LocalAdb.grantAllPermissions(c: Context?, cb: Callback?) {
    grantAllPermissions(c, c != null && getAdbMode(c) == ADB_MODE_SECURE_CLOSE, cb)
}

internal fun LocalAdb.grantAllPermissions(c: Context?, closeAdbAfter: Boolean, cb: Callback?) {
    if (c == null) {
        if (cb != null) cb.onResult(false, "NO_CONTEXT")
        return
    }
    setIntentionalRevokeActive(c, false)
    // If Secure Mode is active and WRITE_SECURE_SETTINGS + DUMP are already granted, repair
    // in-process without touching ADB!
    if (
        (getAdbMode(c) == ADB_MODE_SECURE_CLOSE &&
            hasWriteSecureSettings(c) &&
            hasDumpPermission(c) &&
            repairPermissionsViaSecureSettings(c))
    ) {
        portReachable = false
        ensureKeepAliveWatchdog(c)
        if (PowerService.instance != null) {
            PowerService.instance!!.syncVolumeHoldFix()
        }
        if (cb != null) cb.onResult(true, "SECURE_SETTINGS")
        return
    }
    if (setupGrantInProgress) {
        return
    }
    setupGrantInProgress = true
    Thread(
            {
                try {
                    val pkg = c.getPackageName()
                    val cmds = ArrayList<String?>()

                    // 0. Grant WRITE_SECURE_SETTINGS, DUMP, SET_VOLUME_KEY_LONG_PRESS_LISTENER,
                    // and READ_TV_LISTINGS
                    cmds.add(
                        "pm grant " +
                            pkg +
                            " android.permission.WRITE_SECURE_SETTINGS 2>/dev/null"
                    )
                    cmds.add("pm grant " + pkg + " android.permission.DUMP 2>/dev/null")
                    cmds.add(
                        "pm grant " +
                            pkg +
                            " android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER 2>/dev/null"
                    )
                    cmds.add(
                        "pm grant " + pkg + " android.permission.READ_TV_LISTINGS 2>/dev/null"
                    )
                    cmds.add("appops set " + pkg + " READ_TV_LISTINGS allow 2>/dev/null")
                    cmds.add("settings put global hidden_api_policy 1 2>/dev/null")
                    cmds.add("settings put global hidden_api_policy_p_apps 1 2>/dev/null")
                    cmds.add("settings put global hidden_api_policy_pre_p_apps 1 2>/dev/null")

                    // 1. Runtime Location permissions (only if not already granted)
                    try {
                        if (
                            (c.checkSelfPermission(
                                android.Manifest.permission.ACCESS_FINE_LOCATION
                            ) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                        ) {
                            cmds.add(
                                "pm grant " +
                                    pkg +
                                    " android.permission.ACCESS_FINE_LOCATION 2>/dev/null"
                            )
                            cmds.add(
                                "pm grant " +
                                    pkg +
                                    " android.permission.ACCESS_COARSE_LOCATION 2>/dev/null"
                            )
                        }
                    } catch (ignored: Throwable) {}

                    // 2. Storage permissions (only if not already granted — avoids Android
                    // 11/12 StorageManagerService killUid loop!)
                    try {
                        if (android.os.Build.VERSION.SDK_INT >= 30) {
                            if (!android.os.Environment.isExternalStorageManager()) {
                                cmds.add(
                                    "appops set " +
                                        pkg +
                                        " MANAGE_EXTERNAL_STORAGE allow 2>/dev/null"
                                )
                            }
                        } else {
                            if (
                                (c.checkSelfPermission(
                                    android.Manifest.permission.READ_EXTERNAL_STORAGE
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                            ) {
                                cmds.add(
                                    "pm grant " +
                                        pkg +
                                        " android.permission.READ_EXTERNAL_STORAGE 2>/dev/null"
                                )
                            }
                            if (
                                (c.checkSelfPermission(
                                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                            ) {
                                cmds.add(
                                    "pm grant " +
                                        pkg +
                                        " android.permission.WRITE_EXTERNAL_STORAGE 2>/dev/null"
                                )
                            }
                        }
                    } catch (ignored: Throwable) {}

                    try {
                        if (
                            android.os.Build.VERSION.SDK_INT < 26 ||
                                !c.getPackageManager()!!.canRequestPackageInstalls()
                        ) {
                            cmds.add(
                                "appops set " +
                                    pkg +
                                    " REQUEST_INSTALL_PACKAGES allow 2>/dev/null"
                            )
                        }
                    } catch (ignored: Throwable) {}

                    cmds.add("appops set " + pkg + " GET_USAGE_STATS allow 2>/dev/null")
                    cmds.add(
                        "appops set " + pkg + " ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null"
                    )

                    // 3. Notification Listener & MediaSession access (both cmd notification
                    // allow_listener and
                    // enabled_notification_listeners setting, so low-RAM Android TVs also allow
                    // MediaSessionManager!)
                    cmds.add(
                        "pm grant " +
                            pkg +
                            " android.permission.MEDIA_CONTENT_CONTROL 2>/dev/null"
                    )
                    if (!MediaWatchService.granted(c)) {
                        cmds.add(
                            "cmd notification allow_listener " +
                                pkg +
                                "/" +
                                MediaWatchService::class.java.getName() +
                                " 2>/dev/null"
                        )
                        val ourNotif = pkg + "/" + MediaWatchService::class.java.getName()
                        var curNotif: String? = ""
                        try {
                            curNotif =
                                Settings.Secure.getString(
                                    c.getContentResolver(),
                                    "enabled_notification_listeners",
                                )
                        } catch (ignored: Throwable) {}

                        val newNotif =
                            if (
                                (curNotif == null ||
                                    curNotif.trim({ it <= ' ' }).isEmpty() ||
                                    "null"
                                        .equals(
                                            curNotif.trim({ it <= ' ' }),
                                            ignoreCase = true,
                                        ))
                            )
                                ourNotif
                            else
                                (if (curNotif.contains(ourNotif)) curNotif
                                else (curNotif + ":" + ourNotif))
                        cmds.add(
                            "settings put secure enabled_notification_listeners '" +
                                newNotif +
                                "'"
                        )
                    }

                    // 4. Accessibility Service (never toggle accessibility_enabled 0, only
                    // update if needed)
                    var existingAcc: String? = ""
                    try {
                        existingAcc =
                            Settings.Secure.getString(
                                c.getContentResolver(),
                                "enabled_accessibility_services",
                            )
                    } catch (ignored: Exception) {}

                    val newAcc = buildCleanAccessibilityServicesList(c, existingAcc)
                    cmds.add(
                        "settings put secure enabled_accessibility_services '" + newAcc + "'"
                    )
                    cmds.add("settings put secure accessibility_enabled 1")

                    // 5. Default Home Role + Preferred Home Activity (compatible with Android
                    // 9, 10, 11, 12, 14)
                    cmds.add(
                        "cmd role add-role-holder --user 0 android.app.role.HOME " +
                            pkg +
                            " 1 2>/dev/null"
                    )
                    cmds.add(
                        "cmd role add-role-holder --user 0 android.app.role.HOME " +
                            pkg +
                            " 2>/dev/null"
                    )
                    cmds.add(
                        "cmd package set-home-activity --user 0 " +
                            pkg +
                            "/" +
                            MainActivity::class.java.getName() +
                            " 2>/dev/null"
                    )
                    cmds.add(
                        "cmd package set-home-activity --user 0 " +
                            pkg +
                            "/.MainActivity 2>/dev/null"
                    )
                    cmds.add(
                        "cmd package set-home-activity " +
                            pkg +
                            "/" +
                            MainActivity::class.java.getName() +
                            " 2>/dev/null"
                    )
                    cmds.add(
                        "pm set-home-activity --user 0 " +
                            pkg +
                            "/" +
                            MainActivity::class.java.getName() +
                            " 2>/dev/null"
                    )

                    // 6. If Secure Mode (closeAdbAfter) was requested, close ADB right at the
                    // end of setup
                    if (closeAdbAfter) {
                        cmds.add("settings put global adb_enabled 0 2>/dev/null")
                    }

                    // Connect to the first reachable host/port only so we NEVER trigger a
                    // second RSA key prompt!
                    val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                    var targetHost: String? = null
                    var targetPort = -1
                    for (h in hosts) {
                        if (h == null || h.isEmpty()) continue
                        val p = resolveOpenPort(c, h, 800)
                        if (p > 0) {
                            targetHost = h
                            targetPort = p
                            break
                        }
                    }

                    var lastErr: Exception? = null
                    if (targetHost != null && targetPort > 0) {
                        try {
                            runShellCommandsOnHost(c, targetHost, targetPort, cmds, null)
                            setPaired(c, true)
                            repairPermissionsViaSecureSettings(c)
                            setupGrantInProgress = false
                            ensureKeepAliveWatchdog(c)
                            if (closeAdbAfter || getAdbMode(c) == ADB_MODE_SECURE_CLOSE) {
                                try {
                                    Thread.sleep(350L)
                                } catch (ignored: InterruptedException) {}

                                portReachable = false
                            } else {
                                portReachable = true
                            }
                            if (PowerService.instance != null) {
                                PowerService.instance!!.syncVolumeHoldFix()
                            }
                            if (cb != null)
                                cb.onResult(true, if (closeAdbAfter) "CLOSED_ADB" else null)
                            return@Thread
                        } catch (e: Exception) {
                            lastErr = e
                        }
                    }

                    // If ADB port is already closed, check if WRITE_SECURE_SETTINGS is already
                    // granted!
                    if (hasWriteSecureSettings(c) && repairPermissionsViaSecureSettings(c)) {
                        setupGrantInProgress = false
                        ensureKeepAliveWatchdog(c)
                        if (cb != null) cb.onResult(true, "SECURE_SETTINGS")
                        return@Thread
                    }

                    if (cb != null) {
                        if (lastErr != null) {
                            cb.onResult(false, lastErr.message)
                        } else {
                            cb.onResult(false, "PORT_CLOSED")
                        }
                    }
                } finally {
                    setupGrantInProgress = false
                }
            },
            "local-adb",
        )
        .start()
}
