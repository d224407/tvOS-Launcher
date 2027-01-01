package com.techgenius.tvoslauncher.adb

import android.content.Context
import android.provider.Settings
import android.util.Base64
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.adb.LocalAdb.BatchProgressListener
import com.techgenius.tvoslauncher.adb.LocalAdb.Packet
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

internal fun LocalAdb.readSystemPropertyInt(key: String?): Int {
    try {
        val sp = Class.forName("android.os.SystemProperties")
        val m = sp.getMethod("get", String::class.java, String::class.java)
        val `val` = m.invoke(null, key, "") as String?
        if (`val` != null && !`val`.trim({ it <= ' ' }).isEmpty()) {
            return Integer.parseInt(`val`.trim({ it <= ' ' }))
        }
    } catch (ignored: Throwable) {}

    return -1
}

internal fun LocalAdb.scanProcListeningPorts(): List<Int?> {
    val res = ArrayList<Int?>()
    val files = arrayOf<String?>("/proc/net/tcp6", "/proc/net/tcp")
    for (path in files) {
        val f = File(path!!)
        if (!f.exists() || !f.canRead()) continue
        try {
            java.io
                .BufferedReader(java.io.FileReader(f))
                .use({ br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        val trimmed = line!!.trim({ it <= ' ' })
                        if (trimmed.isEmpty() || trimmed.startsWith("sl")) continue
                        val parts =
                            trimmed
                                .split(("\\s+").toRegex())
                                .dropLastWhile({ it.isEmpty() })
                                .toTypedArray()
                        if (parts.size < 4) continue
                        // State 0A = TCP_LISTEN
                        if (!"0A".equals(parts[3], ignoreCase = true)) continue
                        val localAddr = parts[1]
                        val colon = localAddr.lastIndexOf(':')
                        if (colon > 0 && colon + 1 < localAddr.length) {
                            val port = Integer.parseInt(localAddr.substring(colon + 1), 16)
                            if ((port >= 5000 && port <= 5600) && !res.contains(port)) {
                                res.add(port)
                            }
                        }
                    }
                })
        } catch (ignored: Throwable) {}
    }
    return res
}

internal fun LocalAdb.resolveOpenPort(c: Context?, host: String?, timeoutMs: Int): Int {
    if (host == null || host.isEmpty()) return -1
    if (c != null && getAdbMode(c) == ADB_MODE_WIFI) {
        val ep = AdbWifi.resolveConnectEndpoint(c, timeoutMs)
        if (ep != null && ep.port > 0) {
            if (host == ep.host || isPortOpen(host, ep.port, timeoutMs)) {
                AdbWifi.saveConnectEndpoint(
                    c,
                    if (ep.host != null && !ep.host.isEmpty()) ep.host else host,
                    ep.port,
                )
                return ep.port
            }
        }
        return -1
    }
    val candidates = getCandidateAdbPorts(c)
    for (port in candidates) {
        if (isPortOpen(host, port!!, timeoutMs)) {
            saveActiveAdbPort(c, port)
            return port
        }
    }
    return -1
}

internal fun LocalAdb.isPaired(c: Context?): Boolean {
    if (c == null) return false
    if (getAdbMode(c) == ADB_MODE_WIFI) {
        return AdbWifi.isWifiPaired(c)
    }
    return c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!.getBoolean(
        "paired",
        false,
    )
}

internal fun LocalAdb.setPairedPublic(c: Context?, `val`: Boolean) {
    setPaired(c, `val`)
}

internal fun LocalAdb.setPaired(c: Context?, `val`: Boolean) {
    if (c == null) return
    c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
        .edit()!!
        .putBoolean("paired", `val`)!!
        .apply()
}

internal fun LocalAdb.isIntentionalRevokeActive(c: Context?): Boolean {
    if (c == null) return false
    return c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!.getBoolean(
        "intentional_revoke",
        false,
    )
}

internal fun LocalAdb.setIntentionalRevokeActive(c: Context?, `val`: Boolean) {
    if (c == null) return
    c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
        .edit()!!
        .putBoolean("intentional_revoke", `val`)!!
        .apply()
}

internal fun LocalAdb.hasWriteSecureSettings(c: Context?): Boolean {
    if (c == null) return false
    try {
        return (c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED)
    } catch (t: Throwable) {
        return false
    }
}

/**
 * Keep Alive is ON by default since v2.0.7 (works with Secure Mode via WRITE_SECURE_SETTINGS
 * without touching ADB, or via Local ADB when Persistent ADB Mode is selected).
 */
internal fun LocalAdb.isKeepAliveEnabled(c: Context?): Boolean {
    if (c == null) return true
    val sp = c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)
    if (!sp!!.getBoolean("keep_alive_v207_default_on", false)) {
        sp.edit()!!
            .putBoolean("keep_alive_v207_default_on", true)!!
            .putBoolean("keep_alive", true)!!
            .apply()
    }
    return sp.getBoolean("keep_alive", true)
}

internal fun LocalAdb.setKeepAliveEnabled(c: Context?, enabled: Boolean) {
    if (c == null) return
    c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
        .edit()!!
        .putBoolean("keep_alive_v207_default_on", true)!!
        .putBoolean("keep_alive", enabled)!!
        .apply()
    if (enabled) {
        setIntentionalRevokeActive(c, false)
        ensureKeepAliveWatchdog(c)
        checkAndRepairPermissionsIfNeeded(c, true)
    } else {
        KEEP_ALIVE_HANDLER.removeCallbacks(KEEP_ALIVE_TICK)
        KEEP_ALIVE_HANDLER.removeCallbacks(CHECK_DISCONNECTED_SERVICE)
        serviceCheckScheduled = false
        keepAliveWatchdogScheduled = false
        if (accSettingsObserver != null) {
            try {
                c.getApplicationContext()!!
                    .getContentResolver()!!
                    .unregisterContentObserver(accSettingsObserver!!)
            } catch (ignored: Throwable) {}

            accSettingsObserver = null
        }
    }
}

internal fun LocalAdb.probePortAsync(c: Context?, onDone: Runnable?) {
    if (c != null && getAdbMode(c) == ADB_MODE_SECURE_CLOSE) {
        portReachable = false
        if (onDone != null) onDone.run()
        return
    }
    Thread(
            {
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                var open = false
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    if (resolveOpenPort(c, h, 450) > 0) {
                        open = true
                        break
                    }
                }
                portReachable =
                    (c == null ||
                        getAdbMode(c) == ADB_MODE_PERSISTENT ||
                        getAdbMode(c) == ADB_MODE_WIFI) && open
                if (onDone != null) onDone.run()
            },
            "adb-probe",
        )
        .start()
}

internal fun LocalAdb.isPortOpen(host: String?, port: Int, timeoutMs: Int): Boolean {
    try {
        Socket()
            .use({ s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                return true
            })
    } catch (e: Exception) {
        return false
    }
}

internal fun LocalAdb.localLanIp(): String? {
    try {
        for (ni in
            java.util.Collections.list<NetworkInterface?>(
                java.net.NetworkInterface.getNetworkInterfaces()!!
            )) {
            if (!ni!!.isUp() || ni.isLoopback()) continue
            for (a in java.util.Collections.list<InetAddress?>(ni.getInetAddresses()!!)) {
                if (a is java.net.Inet4Address && !a.isLoopbackAddress()) {
                    return a.getHostAddress()
                }
            }
        }
    } catch (ignored: Exception) {}

    return null
}

internal fun LocalAdb.forceStopPackagesAsync(c: Context?, pkgs: List<String?>?) {
    if (
        c == null ||
            getAdbMode(c) == ADB_MODE_SECURE_CLOSE ||
            pkgs == null ||
            pkgs.isEmpty() ||
            !isPaired(c)
    )
        return
    Thread(
            {
                val sb = StringBuilder()
                for (p in pkgs) {
                    if (p == null || p.isEmpty() || p == c.getPackageName()) continue
                    if (sb.length > 0) sb.append("; ")
                    sb.append("am force-stop ").append(p)
                }
                if (sb.length == 0) return@Thread
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(c, h, 400)
                    if (port <= 0) continue
                    try {
                        runShellCommand(c, h, port, sb.toString())
                        return@Thread
                    } catch (ignored: Exception) {}
                }
            },
            "local-adb-forcestop",
        )
        .start()
}

@Throws(Exception::class)
internal fun LocalAdb.execShellOutput(c: Context?, shellCmd: String?): String? {
    val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
    var lastErr: Exception? = null
    for (h in hosts) {
        if (h == null || h.isEmpty()) continue
        val port = resolveOpenPort(c, h, 600)
        if (port <= 0) continue
        try {
            val out = runShellCommandOutput(c, h, port, shellCmd)
            portReachable = true
            setPaired(c, true)
            return out
        } catch (e: Exception) {
            lastErr = e
        }
    }
    if (lastErr != null) throw lastErr
    throw Exception("PORT_CLOSED")
}

/**
 * Runs each shell command in its own separate `shell:` stream over a single authenticated ADB
 * socket (matching CleanYourTV's rule: "Run pm commands one per shell call, chained commands
 * may silently stop after the first").
 */
internal fun LocalAdb.execShellSequential(
    c: Context?,
    commands: List<String?>?,
    progress: BatchProgressListener?,
): Boolean {
    val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
    for (h in hosts) {
        if (h == null || h.isEmpty()) continue
        val port = resolveOpenPort(c, h, 600)
        if (port <= 0) continue
        try {
            runShellCommandsOnHost(c, h, port, commands, progress)
            portReachable = true
            setPaired(c, true)
            return true
        } catch (ignored: Exception) {}
    }
    return false
}

internal fun LocalAdb.shellSingleQuote(s: String?): String {
    if (s == null) return "''"
    return "'" + s.replace("'", "'\\''") + "'"
}

@Throws(Exception::class)
internal fun LocalAdb.runSingleShellStream(
    `in`: DataInputStream?,
    out: OutputStream?,
    localId: Int,
    cmd: String?,
): String {
    sendPacket(
        out,
        A_OPEN,
        localId,
        0,
        ("shell:" + cmd + "\u0000").toByteArray(StandardCharsets.UTF_8),
    )
    val sb = StringBuilder()
    while (true) {
        val p = readPacket(`in`!!)
        if (p.arg1 != localId) {
            continue
        }
        if (p.command == A_WRTE) {
            sendPacket(out, A_OKAY, localId, p.arg0, null)
            if (p.data != null && p.data!!.size > 0) {
                sb.append(String(p.data!!, StandardCharsets.UTF_8!!))
            }
        } else if (p.command == A_CLSE) {
            sendPacket(out, A_CLSE, localId, p.arg0, null)
            break
        }
    }
    return sb.toString()
}

@Throws(Exception::class)
internal fun LocalAdb.runExecWriteStream(
    `in`: DataInputStream?,
    out: OutputStream?,
    localId: Int,
    execCmd: String?,
    file: File?,
    chunkCap: Int,
): String {
    sendPacket(
        out,
        A_OPEN,
        localId,
        0,
        ("exec:" + execCmd + "\u0000").toByteArray(StandardCharsets.UTF_8),
    )
    var remoteId = -1
    val writeOut = StringBuilder()
    var closedEarly = false
    while (remoteId < 0) {
        val resp = readPacket(`in`!!)
        if (resp.arg1 != localId) {
            continue
        }
        if (resp.command == A_OKAY) {
            remoteId = resp.arg0
        } else if (resp.command == A_CLSE) {
            sendPacket(out, A_CLSE, localId, resp.arg0, null)
            closedEarly = true
            break
        } else if (resp.command == A_WRTE) {
            sendPacket(out, A_OKAY, localId, resp.arg0, null)
            if (resp.data != null && resp.data!!.size > 0) {
                writeOut.append(String(resp.data!!, StandardCharsets.UTF_8!!))
            }
        }
    }
    if (!closedEarly && remoteId >= 0) {
        FileInputStream(file)
            .use({ fis ->
                val buf = ByteArray(chunkCap)
                var r = 0
                while (!closedEarly && fis.read(buf).also { r = it } > 0) {
                    val chunk = if ((r == buf.size)) buf else java.util.Arrays.copyOf(buf, r)
                    sendPacket(out, A_WRTE, localId, remoteId, chunk)
                    while (true) {
                        val ack = readPacket(`in`!!)
                        if (ack.arg1 != localId) {
                            continue
                        }
                        if (ack.command == A_OKAY) {
                            break
                        } else if (ack.command == A_WRTE) {
                            sendPacket(out, A_OKAY, localId, ack.arg0, null)
                            if (ack.data != null && ack.data!!.size > 0) {
                                writeOut.append(String(ack.data!!, StandardCharsets.UTF_8!!))
                            }
                        } else if (ack.command == A_CLSE) {
                            sendPacket(out, A_CLSE, localId, ack.arg0, null)
                            closedEarly = true
                            break
                        }
                    }
                }
            })
        while (!closedEarly) {
            val p = readPacket(`in`!!)
            if (p.arg1 != localId) {
                continue
            }
            if (p.command == A_WRTE) {
                sendPacket(out, A_OKAY, localId, p.arg0, null)
                if (p.data != null && p.data!!.size > 0) {
                    writeOut.append(String(p.data!!, StandardCharsets.UTF_8!!))
                }
            } else if (p.command == A_CLSE) {
                sendPacket(out, A_CLSE, localId, p.arg0, null)
                break
            }
        }
    }
    return writeOut.toString()
}

internal fun LocalAdb.extractCommitOutput(rawOut: String?): String {
    if (rawOut == null) return ""
    val idx = rawOut.indexOf("COMMIT_OUT:")
    if (idx >= 0) {
        return rawOut.substring(idx + "COMMIT_OUT:".length).trim({ it <= ' ' })
    }
    return rawOut.trim({ it <= ' ' })
}

internal fun LocalAdb.extractSessionId(pmCreateOutput: String?): String {
    if (pmCreateOutput == null) return ""
    val open = pmCreateOutput.indexOf('[')
    if (open < 0) return ""
    val close = pmCreateOutput.indexOf(']', open + 1)
    if (close <= open + 1) return ""
    val candidate = pmCreateOutput.substring(open + 1, close).trim({ it <= ' ' })
    for (i in 0 until candidate.length) {
        val ch = candidate.get(i)
        if (ch < '0' || ch > '9') return ""
    }
    return candidate
}

@Throws(Exception::class)
internal fun LocalAdb.runShellCommand(c: Context?, host: String?, port: Int, shellCmd: String?) {
    runShellCommandOutput(c, host, port, shellCmd)
}

@Throws(Exception::class)
internal fun LocalAdb.runShellCommandOutput(
    c: Context?,
    host: String?,
    port: Int,
    shellCmd: String?,
    readTimeoutMs: Int = 15000,
): String? {
    val res =
        runShellCommandsOnHost(c, host, port, listOf<String?>(shellCmd), null, readTimeoutMs)
    return if (res.isEmpty()) "" else res.get(0)
}

@Throws(Exception::class)
internal fun LocalAdb.runShellCommandsOnHost(
    c: Context?,
    host: String?,
    port: Int,
    commands: List<String?>?,
    progress: BatchProgressListener?,
    readTimeoutMs: Int = 15000,
): List<String?> {
    synchronized(ADB_SESSION_LOCK) {
        val kp = getOrCreateKeyPair(c)
        Socket()
            .use({ socket ->
                socket.connect(InetSocketAddress(host, port), 2500)
                socket.setTcpNoDelay(true)
                socket.setSoTimeout(
                    35000
                ) // Allow up to 35s for user to tap "Allow USB debugging" on TV
                var `in`: DataInputStream? = DataInputStream(socket.getInputStream())
                var out = socket.getOutputStream()

                // 1. Send CNXN with consistent host identity so adbd only prompts once for our
                // RSA key
                val banner = "host::tvoslauncher\u0000".toByteArray(StandardCharsets.UTF_8)
                sendPacket(out, A_CNXN, A_VERSION, MAX_PAYLOAD, banner)

                var tlsSock: javax.net.ssl.SSLSocket? = null
                try {
                    var sentSignature = false
                    var sentPubKey = false
                    while (true) {
                        val p = readPacket(`in`!!)
                        if (p.command == A_CNXN) {
                            if (tlsSock == null) {
                                saveActiveAdbPort(c, port)
                                setPaired(c, true)
                            }
                            break
                        } else if (p.command == A_STLS) {
                            sendPacket(out, A_STLS, A_STLS_VERSION, 0, null)
                            tlsSock = AdbWifi.upgradeSocketToTls(kp, socket, host, port)
                            `in` = DataInputStream(tlsSock.getInputStream())
                            out = tlsSock.getOutputStream()
                        } else if (p.command == A_AUTH) {
                            if (p.arg0 == ADB_AUTH_TOKEN) {
                                if (!sentSignature) {
                                    sentSignature = true
                                    val sig =
                                        signToken(kp!!.getPrivate() as RSAPrivateKey?, p.data!!)
                                    sendPacket(out, A_AUTH, ADB_AUTH_SIGNATURE, 0, sig)
                                } else if (!sentPubKey) {
                                    sentPubKey = true
                                    val pubKeyPayload =
                                        encodeAndroidRsaPublicKey(
                                            (kp!!.getPublic() as RSAPublicKey?)!!
                                        )
                                    sendPacket(
                                        out,
                                        A_AUTH,
                                        ADB_AUTH_RSAPUBLICKEY,
                                        0,
                                        pubKeyPayload,
                                    )
                                } else {
                                    throw Exception("ADB_AUTH_REJECTED")
                                }
                            } else {
                                throw Exception("Unexpected AUTH arg0: " + p.arg0)
                            }
                        } else {
                            throw Exception("Unexpected ADB response: " + p.command)
                        }
                    }

                    if (tlsSock != null) {
                        tlsSock.setSoTimeout(Math.max(15000, readTimeoutMs))
                    } else {
                        socket.setSoTimeout(Math.max(15000, readTimeoutMs))
                    }
                    val outputs = java.util.ArrayList<String?>(commands!!.size)
                    val total = commands.size
                    for (i in 0 until total) {
                        val shellCmd = commands.get(i)
                        val localId = i + 1
                        val openData =
                            ("shell:" + shellCmd + "\u0000").toByteArray(StandardCharsets.UTF_8)
                        sendPacket(out, A_OPEN, localId, 0, openData)

                        val sb = StringBuilder()
                        while (true) {
                            val p = readPacket(`in`!!)
                            if (p.command == A_WRTE) {
                                sendPacket(out, A_OKAY, localId, p.arg0, null)
                                if (p.data != null && p.data!!.size > 0) {
                                    sb.append(String(p.data!!, StandardCharsets.UTF_8!!))
                                }
                            } else if (p.command == A_CLSE) {
                                sendPacket(out, A_CLSE, localId, p.arg0, null)
                                break
                            }
                        }
                        val outStr = sb.toString()
                        outputs.add(outStr)
                        if (progress != null) {
                            progress.onStep(i + 1, total, shellCmd, outStr)
                        }
                    }
                    return outputs
                } finally {
                    if (tlsSock != null) {
                        try {
                            tlsSock.close()
                        } catch (ignored: Throwable) {}
                    }
                }
            })
    }
}

@Throws(Exception::class)
internal fun LocalAdb.sendPacket(
    out: OutputStream?,
    command: Int,
    arg0: Int,
    arg1: Int,
    data: ByteArray?,
) {
    val len = if (data == null) 0 else data.size
    var sum = 0
    if (data != null) {
        for (b in data) {
            sum += (b.toInt() and 0xFF)
        }
    }
    val pkt = ByteBuffer.allocate(24 + len).order(ByteOrder.LITTLE_ENDIAN!!)
    pkt.putInt(command)
    pkt.putInt(arg0)
    pkt.putInt(arg1)
    pkt.putInt(len)
    pkt.putInt(sum)
    pkt.putInt(command.inv())
    if (len > 0) {
        pkt.put(data!!)
    }
    out!!.write(pkt.array())
    out.flush()
}

@Throws(Exception::class)
internal fun LocalAdb.readPacket(`in`: DataInputStream): Packet {
    val hdrBytes = ByteArray(24)
    `in`.readFully(hdrBytes)
    val hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN!!)
    val p = Packet()
    p.command = hdr.getInt()
    p.arg0 = hdr.getInt()
    p.arg1 = hdr.getInt()
    val len = hdr.getInt()
    hdr.getInt() // checksum
    hdr.getInt() // magic
    if (len > 0) {
        p.data = ByteArray(len)
        `in`.readFully(p.data)
    } else {
        p.data = ByteArray(0)
    }
    return p
}

@Throws(Exception::class)
internal fun LocalAdb.signToken(privKey: RSAPrivateKey?, token: ByteArray): ByteArray? {
    val digestInfo = ByteArray(SHA1_DIGEST_INFO_PREFIX.size + token.size)
    System.arraycopy(SHA1_DIGEST_INFO_PREFIX, 0, digestInfo, 0, SHA1_DIGEST_INFO_PREFIX.size)
    System.arraycopy(token, 0, digestInfo, SHA1_DIGEST_INFO_PREFIX.size, token.size)
    val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
    cipher!!.init(Cipher.ENCRYPT_MODE, privKey)
    return cipher.doFinal(digestInfo)
}

internal fun LocalAdb.toLittleEndian256(`val`: BigInteger): ByteArray {
    val be = `val`.toByteArray()
    val le = ByteArray(256)
    val srcEnd = be!!.size
    val copyLen = Math.min(256, srcEnd)
    for (i in 0 until copyLen) {
        le[i] = be[srcEnd - 1 - i]
    }
    return le
}

@Throws(Exception::class)
internal fun LocalAdb.readAll(f: File): ByteArray {
    val b = ByteArray(f.length().toInt())
    FileInputStream(f)
        .use({ fis ->
            var off = 0
            while (off < b.size) {
                val r = fis.read(b, off, b.size - off)
                if (r <= 0) break
                off += r
            }
        })
    return b
}

internal fun LocalAdb.ensureKeepAliveWatchdog(c: Context?) {
    if (c == null) return
    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
        val appCtx = c.getApplicationContext()
        KEEP_ALIVE_HANDLER.post({ ensureKeepAliveWatchdog(appCtx) })
        return
    }
    keepAliveAppCtx = c.getApplicationContext()
    if (!serviceReconnectInProgress) restoreInterruptedServiceReconnect(keepAliveAppCtx!!)
    registerAccessibilityObserverIfNeeded(keepAliveAppCtx)
    if (!shouldAutoRepairAccessibility(keepAliveAppCtx)) return
    if (!keepAliveWatchdogScheduled) {
        keepAliveWatchdogScheduled = true
        KEEP_ALIVE_HANDLER.removeCallbacks(KEEP_ALIVE_TICK)
        KEEP_ALIVE_HANDLER.postDelayed(KEEP_ALIVE_TICK, 3_000L)
    }
}

internal fun LocalAdb.getStatusLabel(c: Context?): String? {
    val secureGranted = hasWriteSecureSettings(c)
    val mode = getAdbMode(c)
    if (mode == ADB_MODE_SECURE_CLOSE) {
        if (secureGranted) {
            return I18n.resourceString(
                c,
                R.string.text_secure_mode_active_adb_not_used_self_rep,
            )
        }
        return I18n.resourceString(c, R.string.text_secure_mode_needs_one_time_pair_to_grant)
    }
    if (mode == ADB_MODE_WIFI) {
        val wp = AdbWifi.getSavedConnectPort(c)
        val wifiPaired = AdbWifi.isWifiPaired(c)
        val wifiOn = AdbWifi.isWirelessDebuggingSettingEnabled(c)
        if (portReachable && wifiPaired) {
            return I18n.resourceString(
                c,
                R.string.adb_status_wifi_connected,
                if (wp > 0) wp else getActiveAdbPort(c),
            )
        }
        if (wifiPaired && wifiOn) {
            return I18n.resourceString(c, R.string.adb_status_wifi_paired_on)
        }
        if (wifiPaired) {
            return I18n.resourceString(c, R.string.adb_status_wifi_paired_off)
        }
        return I18n.resourceString(c, R.string.adb_status_wifi_not_paired)
    }
    val p = getActiveAdbPort(c)
    val adbOn = isAdbSettingEnabled(c)
    val paired = isPaired(c)
    if (portReachable && paired) {
        return I18n.resourceString(c, R.string.message_connected_paired_port_1_s_open, p)
    }
    if (portReachable) {
        return I18n.resourceString(c, R.string.message_port_1_s_open_ready_to_pair, p)
    }
    if (adbOn && paired) {
        return I18n.resourceString(c, R.string.text_paired_adb_enabled)
    }
    if (adbOn) {
        return I18n.resourceString(c, R.string.text_adb_enabled_not_paired)
    }
    return I18n.resourceString(c, R.string.text_disconnected_adb_off)
}

internal fun LocalAdb.sendKeyEventViaAdbAsync(c: Context?, keyCode: Int): Boolean {
    if (c == null || getAdbMode(c) == ADB_MODE_SECURE_CLOSE || keyCode <= 0 || !isPaired(c))
        return false
    Thread(
            {
                val cmd = "input keyevent " + keyCode
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(c, h, 350)
                    if (port <= 0) continue
                    try {
                        runShellCommand(c, h, port, cmd)
                        return@Thread
                    } catch (ignored: Exception) {}
                }
            },
            "local-adb-keyevent",
        )
        .start()
    return true
}

internal fun LocalAdb.sendLongPressKeyEventViaAdbAsync(c: Context?, keyCode: Int): Boolean {
    if (c == null || getAdbMode(c) == ADB_MODE_SECURE_CLOSE || keyCode <= 0 || !isPaired(c))
        return false
    Thread(
            {
                val cmd = "input keyevent --longpress " + keyCode
                val hosts = arrayOf<String?>("127.0.0.1", localLanIp())
                for (h in hosts) {
                    if (h == null || h.isEmpty()) continue
                    val port = resolveOpenPort(c, h, 350)
                    if (port <= 0) continue
                    try {
                        runShellCommand(c, h, port, cmd)
                        return@Thread
                    } catch (ignored: Exception) {}
                }
            },
            "local-adb-longpress",
        )
        .start()
    return true
}

/**
 * Encodes an RSAPublicKey into Android's 524-byte RSAPublicKey struct (Base64 + "
 * tvoslauncher@tv\0").
 */
internal fun LocalAdb.encodeAndroidRsaPublicKey(pub: RSAPublicKey): ByteArray? {
    val n = pub.getModulus()
    val r32 = BigInteger.ONE.shiftLeft(32)
    val n0inv = r32.subtract(n!!.mod(r32).modInverse(r32)).mod(r32)
    val r = BigInteger.ONE.shiftLeft(2048)
    val rr = r.multiply(r).mod(n)

    val buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN!!)
    buf.putInt(64) // 2048 bits / 32 bits
    buf.putInt(n0inv.toLong().toInt())
    buf.put(toLittleEndian256(n))
    buf.put(toLittleEndian256(rr))
    buf.putInt(pub.getPublicExponent()!!.toInt())

    val b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP)
    return (b64!! + " tvoslauncher@tv\u0000").toByteArray(StandardCharsets.US_ASCII)
}
