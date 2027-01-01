package com.techgenius.tvoslauncher.adb

import android.content.Context
import android.provider.Settings
import android.util.Base64
import com.techgenius.tvoslauncher.adb.LocalAdb.BooleanSupplier
import com.techgenius.tvoslauncher.adb.LocalAdb.Packet
import com.techgenius.tvoslauncher.adb.LocalAdb.VolumeKeyListener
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
 * Streams `getevent -l` over a persistent LocalAdb shell session to detect hardware/IR/BT
 * KEY_VOLUMEUP / KEY_VOLUMEDOWN press, release, and repeat states in real time. Required on
 * Android TV because PhoneWindowManager intercepts volume keys before
 * AccessibilityService.onKeyEvent, while AccessibilityService key filtering disables Android's
 * default volume repeat in InputDispatcher.
 */
internal fun LocalAdb.watchVolumeKeys(c: Context?, listener: VolumeKeyListener?, shouldRun: BooleanSupplier) {
    while (shouldRun.asBoolean()) {
        if (setupGrantInProgress || !isPaired(c)) {
            try {
                Thread.sleep(2500L)
            } catch (ie: InterruptedException) {
                break
            }

            continue
        }
        var connectedOnce = false
        val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
        for (host in hosts) {
            if (!shouldRun.asBoolean() || setupGrantInProgress) break
            if (host == null || host.isEmpty()) continue
            val port = resolveOpenPort(c, host, 600)
            if (port <= 0) continue
            try {
                val kp = getOrCreateKeyPair(c)
                Socket()
                    .use({ s ->
                        s.connect(InetSocketAddress(host, port), 1500)
                        s.setSoTimeout(0)
                        s.setTcpNoDelay(true)
                        var `in`: DataInputStream? = DataInputStream(s.getInputStream())
                        var out = s.getOutputStream()

                        val banner =
                            "host::tvoslauncher\u0000".toByteArray(StandardCharsets.UTF_8)
                        sendPacket(out, A_CNXN, A_VERSION, MAX_PAYLOAD, banner)

                        var msg: Packet? = readPacket(`in`!!)
                        var tlsSock: javax.net.ssl.SSLSocket? = null
                        try {
                            if (msg!!.command == A_STLS) {
                                sendPacket(out, A_STLS, A_STLS_VERSION, 0, null)
                                tlsSock = AdbWifi.upgradeSocketToTls(kp, s, host, port)
                                `in` = DataInputStream(tlsSock.getInputStream())
                                out = tlsSock.getOutputStream()
                                msg = readPacket(`in`)
                            } else if (msg.command == A_AUTH && msg.arg0 == ADB_AUTH_TOKEN) {
                                val sig =
                                    signToken(kp!!.getPrivate() as RSAPrivateKey?, msg.data!!)
                                sendPacket(out, A_AUTH, ADB_AUTH_SIGNATURE, 0, sig)
                                msg = readPacket(`in`)
                                if (msg.command == A_AUTH) {
                                    // Do not send public key from background watcher to avoid
                                    // duplicate RSA prompts
                                    return@use
                                }
                            }
                            if (msg.command != A_CNXN) {
                                return@use
                            }
                            portReachable = true
                            setPaired(c, true)
                            connectedOnce = true

                            val localId = 77
                            val openPayload =
                                "shell:getevent -l 2>/dev/null\u0000"
                                    .toByteArray(StandardCharsets.UTF_8)
                            sendPacket(out, A_OPEN, localId, 0, openPayload)
                            volWatchConnected = true

                            val lineBuf = StringBuilder()
                            while (shouldRun.asBoolean()) {
                                val m = readPacket(`in`)
                                if (m.command == A_OKAY) {
                                    continue
                                } else if (m.command == A_WRTE) {
                                    val remoteId = m.arg0
                                    sendPacket(out, A_OKAY, localId, remoteId, null)
                                    if (m.data != null && m.data!!.size > 0) {
                                        val chunk = String(m.data!!, StandardCharsets.UTF_8!!)
                                        for (i in 0 until chunk.length) {
                                            val ch = chunk.get(i)
                                            if (ch == '\n' || ch == '\r') {
                                                if (lineBuf.length > 0) {
                                                    val line = lineBuf.toString()
                                                    lineBuf.setLength(0)
                                                    var dir = 0
                                                    if (
                                                        line.contains("KEY_VOLUMEUP") ||
                                                            line.contains(" 0073 ")
                                                    ) {
                                                        dir = 1
                                                    } else if (
                                                        line.contains("KEY_VOLUMEDOWN") ||
                                                            line.contains(" 0072 ")
                                                    ) {
                                                        dir = -1
                                                    }
                                                    if (dir != 0) {
                                                        val trimmed = line.trim({ it <= ' ' })
                                                        val isDown =
                                                            trimmed.endsWith("DOWN") ||
                                                                trimmed.endsWith("00000001")
                                                        val isUp =
                                                            trimmed.endsWith("UP") ||
                                                                trimmed.endsWith("00000000")
                                                        val isRepeat =
                                                            trimmed.endsWith("REPEAT") ||
                                                                trimmed.endsWith("00000002")
                                                        if (isDown) {
                                                            listener!!.onVolumeKey(
                                                                dir,
                                                                true,
                                                                false,
                                                            )
                                                        } else if (isRepeat) {
                                                            listener!!.onVolumeKey(
                                                                dir,
                                                                true,
                                                                true,
                                                            )
                                                        } else if (isUp) {
                                                            listener!!.onVolumeKey(
                                                                dir,
                                                                false,
                                                                false,
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
                                                if (lineBuf.length < 512) {
                                                    lineBuf.append(ch)
                                                }
                                            }
                                        }
                                    }
                                } else if (m.command == A_CLSE) {
                                    sendPacket(out, A_CLSE, localId, m.arg0, null)
                                    break
                                } else {
                                    break
                                }
                            }
                        } finally {
                            if (tlsSock != null) {
                                try {
                                    tlsSock.close()
                                } catch (ignored: Throwable) {}
                            }
                        }
                    })
                if (connectedOnce) break
            } catch (ignored: Exception) {} finally {
                volWatchConnected = false
                listener!!.onVolumeKey(0, false, false)
            }
        }
        if (!shouldRun.asBoolean()) break
        try {
            Thread.sleep(if (connectedOnce) 2000L else 5000L)
        } catch (ie: InterruptedException) {
            break
        }
    }
}

internal fun LocalAdb.hasVolumeLongPressPermission(c: Context?): Boolean {
    if (c == null) return false
    try {
        return (c.checkSelfPermission(
            "android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER"
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    } catch (t: Throwable) {
        return false
    }
}

internal fun LocalAdb.grantVolumeLongPressPermissionIfNeeded(c: Context?, onGranted: Runnable?) {
    if (c == null) return
    if (hasDumpPermission(c) && hasVolumeLongPressPermission(c)) {
        if (onGranted != null) onGranted.run()
        return
    }
    if (getAdbMode(c) == ADB_MODE_SECURE_CLOSE || setupGrantInProgress || !isPaired(c)) {
        return
    }
    Thread(
            {
                val pkg = c.getPackageName()
                val script =
                    ("pm grant " +
                        pkg +
                        " android.permission.WRITE_SECURE_SETTINGS 2>/dev/null; " +
                        "pm grant " +
                        pkg +
                        " android.permission.DUMP 2>/dev/null; " +
                        "pm grant " +
                        pkg +
                        " android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER 2>/dev/null; " +
                        "pm grant " +
                        pkg +
                        " android.permission.READ_TV_LISTINGS 2>/dev/null; " +
                        "appops set " +
                        pkg +
                        " READ_TV_LISTINGS allow 2>/dev/null; " +
                        "settings put global hidden_api_policy 1 2>/dev/null; " +
                        "settings put global hidden_api_policy_p_apps 1 2>/dev/null; " +
                        "settings put global hidden_api_policy_pre_p_apps 1 2>/dev/null")
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(c, h, 500)
                    if (port <= 0) continue
                    try {
                        runShellCommand(c, h, port, script)
                        break
                    } catch (ignored: Exception) {}
                }
                if (
                    (hasDumpPermission(c) || hasVolumeLongPressPermission(c)) &&
                        onGranted != null
                ) {
                    KEEP_ALIVE_HANDLER.post(onGranted)
                }
            },
            "local-adb-volperm",
        )
        .start()
}
