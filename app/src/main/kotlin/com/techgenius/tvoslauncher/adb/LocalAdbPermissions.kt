package com.techgenius.tvoslauncher.adb

import android.content.Context
import android.provider.Settings
import android.util.Base64
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.adb.LocalAdb.AdbInstallResult
import com.techgenius.tvoslauncher.adb.LocalAdb.Callback
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.service.syncVolumeHoldFix
import com.techgenius.tvoslauncher.settings.Perms
import com.techgenius.tvoslauncher.ui.I18n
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

internal fun LocalAdb.getActiveAdbPort(c: Context?): Int {
    if (c != null && getAdbMode(c) == ADB_MODE_WIFI) {
        val wp = AdbWifi.getSavedConnectPort(c)
        if (wp > 0) return wp
    }
    val savedWifi = if (c != null) AdbWifi.getSavedConnectPort(c) else -1
    if (c != null && activeAdbPort == 5555) {
        val saved =
            c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!.getInt("adb_port", 5555)
        if (saved > 0 && saved <= 5600 && (savedWifi <= 0 || saved != savedWifi)) {
            activeAdbPort = saved
        }
    }
    // Self-heal if an ADB WiFi high port (e.g. 34069) was ever stored in adb_port
    if (activeAdbPort > 5600 || (savedWifi > 0 && activeAdbPort == savedWifi)) {
        activeAdbPort = 5555
        if (c != null) {
            try {
                c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
                    .edit()!!
                    .putInt("adb_port", 5555)!!
                    .apply()
            } catch (ignored: Throwable) {}
        }
    }
    return if (activeAdbPort > 0) activeAdbPort else 5555
}

internal fun LocalAdb.saveActiveAdbPort(c: Context?, port: Int) {
    if (port <= 0) return
    // Keep ADB WiFi TLS high ports strictly separate from classic TCP ADB ports (e.g. 5555)
    if (c != null && getAdbMode(c) == ADB_MODE_WIFI) return
    val savedWifi = if (c != null) AdbWifi.getSavedConnectPort(c) else -1
    if (port > 5600 || (savedWifi > 0 && port == savedWifi)) return
    activeAdbPort = port
    if (c != null) {
        try {
            c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
                .edit()!!
                .putInt("adb_port", port)!!
                .apply()
        } catch (ignored: Throwable) {}
    }
}

internal fun LocalAdb.getCandidateAdbPorts(c: Context?): List<Int?> {
    val ports = ArrayList<Int?>()
    val savedWifi = if (c != null) AdbWifi.getSavedConnectPort(c) else -1
    val cur = getActiveAdbPort(c)
    if (cur > 0 && cur <= 5600 && (savedWifi <= 0 || cur != savedWifi)) {
        ports.add(cur)
    }
    // Check system properties (e.g. service.adb.tcp.port, persist.adb.tcp.port)
    val propNames =
        arrayOf<String?>(
            "service.adb.tcp.port",
            "persist.adb.tcp.port",
            "persist.vendor.adb.tcp.port",
        )
    for (prop in propNames) {
        val p = readSystemPropertyInt(prop!!.trim({ it <= ' ' }))
        if (p > 0 && p <= 65535 && (savedWifi <= 0 || p != savedWifi) && !ports.contains(p)) {
            ports.add(p)
        }
    }
    val common = intArrayOf(5555, 5070, 5556, 5558, 5037)
    for (p in common) {
        if (!ports.contains(p)) ports.add(p)
    }
    // Also scan /proc/net/tcp6 and /proc/net/tcp for listening standard ADB ports if needed
    for (p in scanProcListeningPorts()) {
        if (!ports.contains(p)) ports.add(p)
    }
    return ports
}

internal fun LocalAdb.getAdbMode(c: Context?): Int {
    if (c == null) return ADB_MODE_SECURE_CLOSE
    val m =
        c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!.getInt(
            "adb_mode",
            ADB_MODE_SECURE_CLOSE,
        )
    if (m == ADB_MODE_WIFI && !AdbWifi.isSupported) {
        return ADB_MODE_SECURE_CLOSE
    }
    return m
}

internal fun LocalAdb.getAdbModeLabel(c: Context?): String? {
    val m = getAdbMode(c)
    if (m == ADB_MODE_WIFI) {
        val wp = AdbWifi.getSavedConnectPort(c)
        return if (wp > 0) I18n.resourceString(c, R.string.adb_mode_wifi_port, wp)
        else I18n.resourceString(c, R.string.adb_mode_wifi)
    }
    val p = getActiveAdbPort(c)
    if (m == ADB_MODE_PERSISTENT) {
        return I18n.resourceString(
            c,
            R.string.message_persistent_adb_mode_keep_port_1_s_open,
            p,
        )
    }
    return I18n.resourceString(c, R.string.text_secure_mode_write_secure_settings_close)
}

internal fun LocalAdb.setAdbMode(c: Context?, mode: Int) {
    var mode = mode
    if (c == null) return
    if (mode == ADB_MODE_WIFI && !AdbWifi.isSupported) {
        mode = ADB_MODE_SECURE_CLOSE
    }
    val prev = getAdbMode(c)
    c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
        .edit()!!
        .putInt("adb_mode", mode)!!
        .apply()
    if (mode == ADB_MODE_SECURE_CLOSE || mode != prev) {
        portReachable = false
        volWatchConnected = false
    }
    if (mode == ADB_MODE_PERSISTENT || mode == ADB_MODE_SECURE_CLOSE) {
        val savedWifi = AdbWifi.getSavedConnectPort(c)
        if (activeAdbPort > 5600 || (savedWifi > 0 && activeAdbPort == savedWifi)) {
            activeAdbPort = 5555
            c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
                .edit()!!
                .putInt("adb_port", 5555)!!
                .apply()
        }
    }
    if (PowerService.instance != null) {
        PowerService.instance!!.syncVolumeHoldFix()
    }
}

internal fun LocalAdb.isUsbAdbSettingEnabled(c: Context?): Boolean {
    try {
        return Settings.Global.getInt(
            c!!.getContentResolver(),
            Settings.Global.ADB_ENABLED,
            0,
        ) == 1
    } catch (ignored: Exception) {
        return false
    }
}

internal fun LocalAdb.isAdbSettingEnabled(c: Context?): Boolean {
    if (c != null && getAdbMode(c) == ADB_MODE_WIFI) {
        return AdbWifi.isWirelessDebuggingSettingEnabled(c)
    }
    return isUsbAdbSettingEnabled(c)
}

/**
 * Closes ADB after granting WRITE_SECURE_SETTINGS, DUMP, and
 * SET_VOLUME_KEY_LONG_PRESS_LISTENER, switches to Secure Mode, and verifies the ADB port is
 * closed.
 */
internal fun LocalAdb.closeAdbPort(c: Context?, cb: Callback?) {
    if (c != null) {
        setAdbMode(c, ADB_MODE_SECURE_CLOSE)
    }
    Thread(
            {
                val pkg = c!!.getPackageName()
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
                        "settings put global hidden_api_policy_pre_p_apps 1 2>/dev/null; " +
                        "settings put global adb_enabled 0 2>/dev/null")
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(c, h, 600)
                    if (port <= 0) continue
                    try {
                        runShellCommand(c, h, port, script)
                        break
                    } catch (ignored: Exception) {}
                }
                if (hasWriteSecureSettings(c)) {
                    try {
                        val cr = c.getContentResolver()
                        Settings.Global.putInt(cr, "hidden_api_policy", 1)
                        Settings.Global.putInt(cr, "hidden_api_policy_p_apps", 1)
                        Settings.Global.putInt(cr, "hidden_api_policy_pre_p_apps", 1)
                        Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 0)
                    } catch (ignored: Throwable) {}
                }
                try {
                    Thread.sleep(500L)
                } catch (ignored: InterruptedException) {}

                var stillOpen = resolveOpenPort(c, "127.0.0.1", 350) > 0
                val lan = localLanIp()
                if (!stillOpen && lan != null && !lan.isEmpty()) {
                    stillOpen = resolveOpenPort(c, lan, 350) > 0
                }
                portReachable = stillOpen
                if (PowerService.instance != null) {
                    PowerService.instance!!.syncVolumeHoldFix()
                }
                if (cb != null) {
                    cb.onResult(!stillOpen, if (stillOpen) "PORT_STILL_OPEN" else "CLOSED")
                }
            },
            "local-adb-close",
        )
        .start()
}

/**
 * Turns USB Debugging (ADB) back ON when WRITE_SECURE_SETTINGS is granted (without enabling
 * Wireless Debugging). If WRITE_SECURE_SETTINGS is not granted, invokes cb.onResult(false,
 * "NO_PERMISSION") so the caller can open Developer Options.
 */
internal fun LocalAdb.enableAdbPort(c: Context?, cb: Callback?) {
    if (c == null) {
        if (cb != null) cb.onResult(false, "NO_CONTEXT")
        return
    }
    Thread(
            {
                var enabledSetting = false
                if (hasWriteSecureSettings(c)) {
                    try {
                        val cr = c.getContentResolver()
                        Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                        enabledSetting = true
                    } catch (ignored: Throwable) {}
                }
                if (
                    !enabledSetting &&
                        !isAdbSettingEnabled(c) &&
                        resolveOpenPort(c, "127.0.0.1", 350) <= 0
                ) {
                    if (cb != null) cb.onResult(false, "NO_PERMISSION")
                    return@Thread
                }
                try {
                    Thread.sleep(550L)
                } catch (ignored: InterruptedException) {}

                var open = resolveOpenPort(c, "127.0.0.1", 450) > 0
                if (!open) {
                    val lan = localLanIp()
                    if (lan != null && !lan.isEmpty()) {
                        open = resolveOpenPort(c, lan, 450) > 0
                    }
                }
                portReachable = open
                if (PowerService.instance != null) {
                    PowerService.instance!!.syncVolumeHoldFix()
                }
                if (cb != null) {
                    cb.onResult(true, if (open) "PORT_OPEN" else "ADB_ENABLED")
                }
            },
            "local-adb-enable",
        )
        .start()
}

internal fun LocalAdb.setDefaultLauncherViaAdb(c: Context?, cb: Callback?) {
    Thread(
            {
                val pkg = c!!.getPackageName()
                val cmds = ArrayList<String?>()
                // Remove stock home role holders first (fixes Android 11 TVs where
                // add-role-holder fails if stock holds it)
                for (stockPkg in Perms.stockTvHomePackages) {
                    cmds.add(
                        "cmd role remove-role-holder --user 0 android.app.role.HOME " +
                            stockPkg +
                            " 2>/dev/null"
                    )
                }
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
                cmds.add(
                    "pm set-home-activity " +
                        pkg +
                        "/" +
                        MainActivity::class.java.getName() +
                        " 2>/dev/null"
                )

                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                var lastErr: Exception? = null
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(c, h, 800)
                    if (port <= 0) continue
                    try {
                        runShellCommandsOnHost(c, h, port, cmds, null)
                        portReachable = true
                        setPaired(c, true)
                        // On Android 11 TVs where the OS still ignores ROLE_HOME, also enable
                        // Home Button Fix if Accessibility is ready
                        if (!Perms.isDefaultHome(c)) {
                            ButtonMapper.setHomeFixEnabled(c, true)
                            if (hasWriteSecureSettings(c)) {
                                repairPermissionsViaSecureSettings(c)
                            }
                        }
                        if (cb != null) cb.onResult(true, null)
                        return@Thread
                    } catch (e: Exception) {
                        lastErr = e
                    }
                }
                // Fallback when ADB port is closed but WRITE_SECURE_SETTINGS is available:
                // enable Home Button Fix + Accessibility
                if (hasWriteSecureSettings(c) && repairPermissionsViaSecureSettings(c)) {
                    ButtonMapper.setHomeFixEnabled(c, true)
                    if (cb != null) cb.onResult(true, "HOME_FIX")
                    return@Thread
                }
                if (cb != null) {
                    cb.onResult(false, if (lastErr != null) lastErr.message else "PORT_CLOSED")
                }
            },
            "local-adb-home",
        )
        .start()
}

internal fun LocalAdb.startActivityViaAdbAsync(c: Context?, pkg: String?, cls: String?): Boolean {
    if (
        c == null ||
            getAdbMode(c) == ADB_MODE_SECURE_CLOSE ||
            pkg == null ||
            pkg.isEmpty() ||
            !isPaired(c)
    )
        return false
    Thread(
            {
                val cmd =
                    if ((cls != null && !cls.isEmpty())) ("am start -n " + pkg + "/" + cls)
                    else ("monkey -p " + pkg + " -c android.intent.category.LAUNCHER 1")
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(c, h, 400)
                    if (port <= 0) continue
                    try {
                        runShellCommand(c, h, port, cmd)
                        return@Thread
                    } catch (ignored: Exception) {}
                }
            },
            "local-adb-start",
        )
        .start()
    return true
}

/**
 * Executes a power command (such as `svc power reboot` or `svc power shutdown`) asynchronously
 * over paired Local ADB when not in Secure Close mode.
 */
internal fun LocalAdb.runPowerCommandViaAdbAsync(c: Context?, shellCmd: String?): Boolean {
    if (
        c == null ||
            getAdbMode(c) == ADB_MODE_SECURE_CLOSE ||
            shellCmd == null ||
            shellCmd.isEmpty() ||
            !isPaired(c)
    ) {
        return false
    }
    val appCtx = c.getApplicationContext()
    Thread(
            {
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(appCtx, h, 500)
                    if (port <= 0) continue
                    try {
                        runShellCommand(appCtx, h, port, shellCmd)
                        return@Thread
                    } catch (ignored: Exception) {}
                }
            },
            "local-adb-power",
        )
        .start()
    return true
}

internal fun LocalAdb.isAdbPortCurrentlyOpen(c: Context?): Boolean {
    val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
    for (h in hosts) {
        if (h == null || h.isEmpty()) continue
        if (resolveOpenPort(c, h, 450) > 0) {
            portReachable = true
            return true
        }
    }
    portReachable = false
    return false
}

internal fun LocalAdb.installApkViaAdb(c: Context?, apkFile: File?): Boolean {
    return installApkViaAdbDetailed(c, apkFile).success
}

/**
 * Installs `apkFile` over Local ADB (classic TCP or Android 11+ Wireless Debugging TLS) on a
 * single authenticated socket:
 * * Never toggles `MANAGE_EXTERNAL_STORAGE` or `REQUEST_INSTALL_PACKAGES` appops mid-update
 *   (which causes Android 11–14 StorageManagerService to `killUid` our process before `pm
 *   install-commit` can run).
 * * Uses plain `pm install-create -r` (and `cmd package install-create -r` fallback) without
 *   `-d`/`-g` flags that fail on non-debuggable production TV builds.
 * * Fails fast (&lt;1s) when ADB RSA authorization was revoked instead of hanging 70 seconds.
 * * Stages via readable shell pipe first, falling back to direct Java-to-ADB `exec:` streaming
 *   and finally legacy `pm install -r` on the same socket.
 * * Uses `trap '' HUP` so post-commit Accessibility restore + `am start` still completes even
 *   after `PackageManagerService` kills our process during install.
 */
internal fun LocalAdb.installApkViaAdbDetailed(c: Context?, apkFile: File?): AdbInstallResult {
    if (c == null || apkFile == null || !apkFile.exists() || apkFile.length() < 10000) {
        return AdbInstallResult.fail(
            AdbInstallResult.CODE_FAILED,
            "APK file missing or invalid",
        )
    }
    val pkg = c.getPackageName()
    val apkSize = apkFile.length()
    val apkAbsPath = apkFile.getAbsolutePath()
    val sdcardUpdatesPath =
        "/storage/emulated/0/Download/tvOSLauncherUpdates/" + apkFile.getName()
    val sdcardFile = File(sdcardUpdatesPath)
    val apkPath =
        if ((sdcardFile.isFile() && sdcardFile.length() == apkSize)) sdcardUpdatesPath
        else apkAbsPath

    // 1. Resolve a single reachable ADB endpoint cleanly once
    val adbMode = getAdbMode(c)
    var targetHost: String? = null
    var targetPort = -1
    if (adbMode == ADB_MODE_WIFI) {
        if (!AdbWifi.isWifiPaired(c)) {
            return AdbInstallResult.fail(
                AdbInstallResult.CODE_AUTH_REQUIRED,
                "ADB WiFi not paired",
            )
        }
        val ep = AdbWifi.resolveConnectEndpoint(c, 800)
        if (ep == null || ep.port <= 0) {
            portReachable = false
            return AdbInstallResult.fail(
                AdbInstallResult.CODE_WIFI_UNAVAILABLE,
                "Wireless Debugging not reachable",
            )
        }
        targetHost = ep.host
        targetPort = ep.port
    } else {
        var p = resolveOpenPort(c, "127.0.0.1", 600)
        if (p > 0) {
            targetHost = "127.0.0.1"
            targetPort = p
        } else {
            val lan = localLanIp()
            if (lan != null && !lan.isEmpty()) {
                p = resolveOpenPort(c, lan, 600)
                if (p > 0) {
                    targetHost = lan
                    targetPort = p
                }
            }
        }
        if (targetHost == null || targetPort <= 0) {
            portReachable = false
            return AdbInstallResult.fail(AdbInstallResult.CODE_PORT_CLOSED, "ADB port not open")
        }
    }

    // 2. Authenticate non-interactively and stage + commit on a single ADB socket
    synchronized(ADB_SESSION_LOCK) {
        var commitStarted = false
        try {
            val kp = getOrCreateKeyPair(c)
            Socket()
                .use({ socket ->
                    socket.connect(InetSocketAddress(targetHost, targetPort), 2500)
                    socket.setTcpNoDelay(true)
                    socket.setSoTimeout(6000)
                    var `in`: DataInputStream? = DataInputStream(socket.getInputStream())
                    var out = socket.getOutputStream()

                    val banner = "host::tvoslauncher\u0000".toByteArray(StandardCharsets.UTF_8)
                    sendPacket(out, A_CNXN, A_VERSION, MAX_PAYLOAD, banner)

                    var sentSignature = false
                    var remoteMaxPayload = MAX_PAYLOAD
                    var tlsSock: javax.net.ssl.SSLSocket? = null
                    try {
                        while (true) {
                            val p = readPacket(`in`!!)
                            if (p.command == A_CNXN) {
                                if (p.arg1 > 0) {
                                    remoteMaxPayload = p.arg1
                                }
                                if (tlsSock == null) {
                                    saveActiveAdbPort(c, targetPort)
                                    setPaired(c, true)
                                }
                                portReachable = true
                                break
                            } else if (p.command == A_STLS) {
                                sendPacket(out, A_STLS, A_STLS_VERSION, 0, null)
                                tlsSock =
                                    AdbWifi.upgradeSocketToTls(
                                        kp,
                                        socket,
                                        targetHost,
                                        targetPort,
                                    )
                                tlsSock.setSoTimeout(8000)
                                `in` = DataInputStream(tlsSock.getInputStream())
                                out = tlsSock.getOutputStream()
                            } else if (p.command == A_AUTH && p.arg0 == ADB_AUTH_TOKEN) {
                                if (!sentSignature) {
                                    sentSignature = true
                                    val sig =
                                        signToken(kp!!.getPrivate() as RSAPrivateKey?, p.data!!)
                                    sendPacket(out, A_AUTH, ADB_AUTH_SIGNATURE, 0, sig)
                                } else {
                                    // Never hang 35-70s waiting for an RSA prompt during
                                    // auto-update;
                                    // fail fast so the manual installer fallback opens
                                    // immediately.
                                    setPaired(c, false)
                                    android.util.Log.w(
                                        "tvOSLauncher",
                                        "ADB update auth rejected on " +
                                            targetHost +
                                            ":" +
                                            targetPort,
                                    )
                                    return AdbInstallResult.fail(
                                        AdbInstallResult.CODE_AUTH_REQUIRED,
                                        "ADB RSA authorization required",
                                    )
                                }
                            } else {
                                return AdbInstallResult.fail(
                                    AdbInstallResult.CODE_AUTH_REQUIRED,
                                    "Unexpected ADB handshake: " + p.command,
                                )
                            }
                        }

                        if (tlsSock != null) {
                            tlsSock.setSoTimeout(45000)
                        } else {
                            socket.setSoTimeout(45000)
                        }

                        val nextLocalId = intArrayOf(1)
                        val quotedApkPath = shellSingleQuote(apkPath)
                        var lastStageErr: String? = ""

                        // 2a. Create PackageInstaller session (plain -r works across Android
                        // 6-15 production builds)
                        var createRes: Array<String?>? =
                            createAdbInstallSession(`in`, out, nextLocalId)
                        var sid: String? = createRes!![0]
                        if (sid!!.isEmpty()) {
                            lastStageErr = createRes[1]
                        }

                        // 2b. Stage Strategy 1: fast shell pipe if apkPath is readable by uid
                        // 2000
                        var staged = false
                        if (!sid.isEmpty()) {
                            val pipeCmd =
                                ("if [ -r " +
                                    quotedApkPath +
                                    " ]; then " +
                                    "cat " +
                                    quotedApkPath +
                                    " | pm install-write -S " +
                                    apkSize +
                                    " " +
                                    sid +
                                    " base.apk - 2>&1; " +
                                    "else echo STAGE_UNREADABLE; fi")
                            val pipeOut =
                                runSingleShellStream(`in`, out, nextLocalId[0]++, pipeCmd)
                            if (pipeOut.contains("Success")) {
                                staged = true
                            } else {
                                lastStageErr = pipeOut.trim({ it <= ' ' })
                                android.util.Log.w(
                                    "tvOSLauncher",
                                    ("ADB stage pipe fallback on " +
                                        targetHost +
                                        ":" +
                                        targetPort +
                                        " (" +
                                        apkPath +
                                        "): " +
                                        lastStageErr),
                                )
                                if (!pipeOut.contains("STAGE_UNREADABLE")) {
                                    // Abandon possibly partial session and create a clean one
                                    // for exec stream
                                    runSingleShellStream(
                                        `in`,
                                        out,
                                        nextLocalId[0]++,
                                        "pm install-abandon " + sid + " 2>/dev/null",
                                    )
                                    createRes = createAdbInstallSession(`in`, out, nextLocalId)
                                    sid = createRes[0]
                                    if (sid!!.isEmpty()) {
                                        lastStageErr = createRes[1]
                                    }
                                }
                            }
                        }

                        // 2c. Stage Strategy 2: stream APK directly from Java over ADB exec:
                        // (works even from private cache)
                        if (!staged && !sid.isEmpty()) {
                            val chunkCap =
                                Math.min(MAX_PAYLOAD, Math.max(1024, remoteMaxPayload))
                            val execCmd =
                                "pm install-write -S " + apkSize + " " + sid + " base.apk -"
                            val writeOut =
                                runExecWriteStream(
                                    `in`,
                                    out,
                                    nextLocalId[0]++,
                                    execCmd,
                                    apkFile,
                                    chunkCap,
                                )
                            if (writeOut.contains("Success")) {
                                staged = true
                                android.util.Log.i(
                                    "tvOSLauncher",
                                    "ADB exec stream staged session " +
                                        sid +
                                        " (" +
                                        apkSize +
                                        " bytes)",
                                )
                            } else {
                                lastStageErr = writeOut.trim({ it <= ' ' })
                                android.util.Log.w(
                                    "tvOSLauncher",
                                    "ADB exec stream write failed for session " +
                                        sid +
                                        ": " +
                                        lastStageErr,
                                )
                                runSingleShellStream(
                                    `in`,
                                    out,
                                    nextLocalId[0]++,
                                    "pm install-abandon " + sid + " 2>/dev/null",
                                )
                                sid = ""
                            }
                        }

                        var existingAcc: String? = ""
                        try {
                            existingAcc =
                                Settings.Secure.getString(
                                    c.getContentResolver(),
                                    "enabled_accessibility_services",
                                )
                        } catch (ignored: Throwable) {}

                        val quotedNewAcc =
                            shellSingleQuote(
                                buildCleanAccessibilityServicesList(c, existingAcc)
                            )
                        val postInstallSubshell =
                            ("(" +
                                "sleep 1; " +
                                "appops set " +
                                pkg +
                                " ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null; " +
                                "settings put secure enabled_accessibility_services " +
                                quotedNewAcc +
                                " 2>/dev/null; " +
                                "settings put secure accessibility_enabled 1 2>/dev/null; " +
                                "am start -n " +
                                pkg +
                                "/.MainActivity -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null " +
                                "|| am start -n " +
                                pkg +
                                "/" +
                                MainActivity::class.java.getName() +
                                " 2>/dev/null" +
                                ") </dev/null >/dev/null 2>&1 &")

                        // 2d. Commit staged session
                        if (staged && !sid.isEmpty()) {
                            val commitCmd =
                                ("trap '' HUP; " +
                                    "OUT=$(pm install-commit " +
                                    sid +
                                    " 2>&1); " +
                                    "echo \"COMMIT_OUT:\$OUT\"; " +
                                    "case \"\$OUT\" in " +
                                    "*Success*) " +
                                    postInstallSubshell +
                                    " ;; " +
                                    "*) pm install-abandon " +
                                    sid +
                                    " 2>/dev/null ;; " +
                                    "esac")
                            commitStarted = true
                            val rawOut =
                                runSingleShellStream(`in`, out, nextLocalId[0]++, commitCmd)
                            val commitOut = extractCommitOutput(rawOut)
                            if (
                                commitOut.contains("Success") && !commitOut.contains("Failure")
                            ) {
                                return AdbInstallResult.ok()
                            }
                            android.util.Log.w(
                                "tvOSLauncher",
                                ("ADB install-commit failed on " +
                                    targetHost +
                                    ":" +
                                    targetPort +
                                    ": " +
                                    commitOut),
                            )
                            return classifyAdbInstallFailure(
                                if (commitOut.isEmpty()) rawOut else commitOut
                            )
                        }

                        // 2e. Stage Strategy 3: legacy direct `pm install -r` fallback (e.g.
                        // older Android 6/7 ROMs)
                        val readableCheck =
                            runSingleShellStream(
                                `in`,
                                out,
                                nextLocalId[0]++,
                                "if [ -r " + quotedApkPath + " ]; then echo READABLE; fi",
                            )
                        if (readableCheck.contains("READABLE")) {
                            val legacyCmd =
                                ("trap '' HUP; " +
                                    "OUT=$(pm install -r " +
                                    quotedApkPath +
                                    " 2>&1); " +
                                    "echo \"COMMIT_OUT:\$OUT\"; " +
                                    "case \"\$OUT\" in " +
                                    "*Success*) " +
                                    postInstallSubshell +
                                    " ;; " +
                                    "esac")
                            commitStarted = true
                            val rawOut =
                                runSingleShellStream(`in`, out, nextLocalId[0]++, legacyCmd)
                            val commitOut = extractCommitOutput(rawOut)
                            if (
                                commitOut.contains("Success") && !commitOut.contains("Failure")
                            ) {
                                return AdbInstallResult.ok()
                            }
                            android.util.Log.w(
                                "tvOSLauncher",
                                ("ADB legacy pm install failed on " +
                                    targetHost +
                                    ":" +
                                    targetPort +
                                    ": " +
                                    commitOut),
                            )
                            return classifyAdbInstallFailure(
                                if (commitOut.isEmpty()) lastStageErr else commitOut
                            )
                        }

                        return classifyAdbInstallFailure(
                            if (lastStageErr!!.isEmpty()) "Could not stage APK over ADB"
                            else lastStageErr
                        )
                    } finally {
                        if (tlsSock != null) {
                            try {
                                tlsSock.close()
                            } catch (ignored: Throwable) {}
                        }
                    }
                })
        } catch (t: Throwable) {
            // If socket closed/reset because PackageManagerService killed our process during
            // commit, install is succeeding!
            if (
                (commitStarted &&
                    ((t is java.io.EOFException ||
                        t is java.net.SocketException ||
                        t is javax.net.ssl.SSLException)))
            ) {
                return AdbInstallResult.ok()
            }
            android.util.Log.w(
                "tvOSLauncher",
                ("ADB install failed on " +
                    targetHost +
                    ":" +
                    targetPort +
                    " (commitStarted=" +
                    commitStarted +
                    ")"),
                t,
            )
            val msg =
                if (t.message != null && !t.message!!.trim({ it <= ' ' }).isEmpty())
                    t.message!!.trim({ it <= ' ' })
                else t.javaClass.getSimpleName()
            if (
                (!commitStarted &&
                    adbMode == ADB_MODE_WIFI &&
                    (t is javax.net.ssl.SSLException || t is java.io.EOFException))
            ) {
                return AdbInstallResult.fail(AdbInstallResult.CODE_AUTH_REQUIRED, msg)
            }
            return AdbInstallResult.fail(AdbInstallResult.CODE_FAILED, msg)
        }
    }
}
