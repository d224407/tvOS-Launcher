package com.techgenius.tvoslauncher.adb

import android.content.Context
import android.provider.Settings
import android.util.Base64
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.SleepReceiver
import com.techgenius.tvoslauncher.adb.LocalAdb.Callback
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

/**
 * Revokes Device Admin, Accessibility, Notification Listener, and Default Home cleanly so the
 * user can uninstall the app on any TV without crashing the app process or locking out ADB on
 * Android 9.
 */
internal fun LocalAdb.revokeAllPermissions(c: Context?, cb: Callback?) {
    if (c == null) {
        if (cb != null) cb.onResult(false, "NO_CONTEXT")
        return
    }
    val appCtx = c.getApplicationContext()
    // 1. Mark intentional revoke and disable Keep Alive so auto-repair does not re-enable
    // Accessibility
    setIntentionalRevokeActive(appCtx, true)
    setKeepAliveEnabled(appCtx, false)

    // 2. Clear sleep timer and preferred Home activity via standard non-destructive Android
    // APIs
    try {
        SleepReceiver.setTimer(appCtx!!, 0)
    } catch (ignored: Throwable) {}

    try {
        appCtx!!.getPackageManager()!!.clearPackagePreferredActivities(appCtx.getPackageName())
    } catch (ignored: Throwable) {}

    val pkg = appCtx!!.getPackageName()
    var existingAcc: String? = ""
    try {
        existingAcc =
            Settings.Secure.getString(
                appCtx.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            )
    } catch (ignored: Exception) {}

    val ourAcc = pkg + "/" + PowerService::class.java.getName()
    val ourShort = pkg!! + "/.PowerService"
    val cleanAcc = StringBuilder()
    if (
        existingAcc != null &&
            !existingAcc.trim({ it <= ' ' }).isEmpty() &&
            !"null".equals(existingAcc.trim({ it <= ' ' }), ignoreCase = true)
    ) {
        for (part in
            existingAcc.split((":").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
            val trimmed = if (part == null) "" else part.trim({ it <= ' ' })
            if (
                (trimmed.isEmpty() ||
                    "null".equals(trimmed, ignoreCase = true) ||
                    trimmed == ourAcc ||
                    trimmed == ourShort)
            ) {
                continue
            }
            if (cleanAcc.length > 0) cleanAcc.append(':')
            cleanAcc.append(trimmed)
        }
    }
    val cleanAccStr = cleanAcc.toString()

    // 3. If WRITE_SECURE_SETTINGS is granted, cleanly remove our Accessibility & Notification
    // Listener in-process
    var updatedInProcess = false
    if (hasWriteSecureSettings(appCtx)) {
        try {
            val cr = appCtx.getContentResolver()
            Settings.Secure.putString(
                cr,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                cleanAccStr,
            )
            if (cleanAccStr.isEmpty()) {
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
            }
            val ourNotif = pkg + "/" + MediaWatchService::class.java.getName()
            val curNotif = Settings.Secure.getString(cr, "enabled_notification_listeners")
            if (curNotif != null && curNotif.contains(ourNotif)) {
                val cleanNotif = StringBuilder()
                for (p in
                    curNotif
                        .split((":").toRegex())
                        .dropLastWhile({ it.isEmpty() })
                        .toTypedArray()) {
                    val t = if (p == null) "" else p.trim({ it <= ' ' })
                    if (t.isEmpty() || t == ourNotif) continue
                    if (cleanNotif.length > 0) cleanNotif.append(':')
                    cleanNotif.append(t)
                }
                Settings.Secure.putString(
                    cr,
                    "enabled_notification_listeners",
                    cleanNotif.toString(),
                )
            }
            updatedInProcess = true
        } catch (ignored: Throwable) {}
    }

    val localUpdated = updatedInProcess
    // 4. Also run non-destructive ADB cleanup commands if ADB port is open (NO `pm revoke` so
    // Android 9 never kills the app!)
    Thread(
            {
                val cmds = ArrayList<String?>()
                cmds.add(
                    "settings put secure enabled_accessibility_services '" + cleanAccStr + "'"
                )
                if (cleanAccStr.isEmpty()) {
                    cmds.add("settings put secure accessibility_enabled 0")
                }
                cmds.add(
                    "cmd notification disallow_listener " +
                        pkg +
                        "/" +
                        MediaWatchService::class.java.getName() +
                        " 2>/dev/null"
                )
                cmds.add(
                    "cmd role remove-role-holder --user 0 android.app.role.HOME " +
                        pkg +
                        " 2>/dev/null"
                )
                cmds.add(
                    "cmd package clear-package-preferred-activities " + pkg + " 2>/dev/null"
                )

                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                var adbRan = false
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(appCtx, h, 600)
                    if (port <= 0) continue
                    try {
                        runShellCommandsOnHost(appCtx, h, port, cmds, null)
                        adbRan = true
                        break
                    } catch (ignored: Exception) {}
                }
                if (cb != null)
                    cb.onResult(
                        true,
                        if ((adbRan || localUpdated)) "ADB_AND_LOCAL" else "LOCAL_ONLY",
                    )
            },
            "local-adb-revoke",
        )
        .start()
}
