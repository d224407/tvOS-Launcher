package com.techgenius.tvoslauncher

import android.content.Context
import android.provider.Settings
import android.util.Base64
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
 * Pure-Java local ADB client (127.0.0.1:5555) for granting tvOS Launcher's system permissions
 * automatically during Easy Setup when ADB / Network Debugging is enabled on the TV.
 */
object LocalAdb {
    private val A_CNXN = 0x4e584e43
    private val A_AUTH = 0x48545541
    private val A_STLS = 0x534c5453
    private val A_OPEN = 0x4e45504f
    private val A_OKAY = 0x59414b4f
    private val A_CLSE = 0x45534c43
    private val A_WRTE = 0x45545257

    private val A_VERSION = 0x01000000
    private val A_STLS_VERSION = 0x01000000
    private val MAX_PAYLOAD = 4096

    private val ADB_AUTH_TOKEN = 1
    private val ADB_AUTH_SIGNATURE = 2
    private val ADB_AUTH_RSAPUBLICKEY = 3

    // ASN.1 DigestInfo prefix for SHA-1 (15 bytes) + 20-byte SHA-1 token = 35 bytes
    private val SHA1_DIGEST_INFO_PREFIX =
        byteArrayOf(
            0x30,
            0x21,
            0x30,
            0x09,
            0x06,
            0x05,
            0x2b,
            0x0e,
            0x03,
            0x02,
            0x1a,
            0x05,
            0x00,
            0x04,
            0x14,
        )

    /**
     * Mode 0: Grant WRITE_SECURE_SETTINGS once via ADB, then close ADB port 5555 (Recommended /
     * Secure).
     */
    val ADB_MODE_SECURE_CLOSE = 0
    /**
     * Mode 1: Keep network ADB enabled on port 5555 for runtime ADB features (CleanYourTV, etc.).
     */
    val ADB_MODE_PERSISTENT = 1
    /**
     * Mode 2: Android 11+ ADB WiFi (Wireless Debugging TLS/SPAKE2 pairing, for Chromecast Google TV
     * Android 14+).
     */
    val ADB_MODE_WIFI = 2

    @Volatile var portReachable = false
    @Volatile var volWatchConnected = false
    @Volatile var activeAdbPort = 5555
    private val ADB_SESSION_LOCK = Any()
    @Volatile var setupGrantInProgress = false
    private val KEEP_ALIVE_HANDLER = android.os.Handler(android.os.Looper.getMainLooper())
    private var keepAliveAppCtx: Context? = null
    private var keepAliveWatchdogScheduled = false
    private var accSettingsObserver: android.database.ContentObserver? = null
    @Volatile private var repairInProgress = false
    @Volatile private var lastRepairAttemptMs = 0L
    private val KEEP_ALIVE_INTERVAL_MS = 60_000L
    private val REPAIR_COOLDOWN_MS = 2_500L
    private val SERVICE_CONNECT_GRACE_MS = 15_000L
    private val SERVICE_RECONNECT_COOLDOWN_MS = 300_000L
    private val SERVICE_RECONNECT_MAX_ATTEMPTS = 3
    private var serviceCheckScheduled = false
    private var serviceReconnectInProgress = false
    private var serviceReconnectAttempts = 0
    private var lastServiceReconnectMs = 0L

    private val KEEP_ALIVE_TICK =
        object : Runnable {
            public override fun run() {
                KEEP_ALIVE_HANDLER.removeCallbacks(this)
                if (keepAliveAppCtx == null || !shouldAutoRepairAccessibility(keepAliveAppCtx)) {
                    keepAliveWatchdogScheduled = false
                    return
                }
                try {
                    val pm = keepAliveAppCtx!!.getSystemService(android.os.PowerManager::class.java)
                    if (pm == null || pm.isInteractive()) {
                        if (!serviceReconnectInProgress)
                            restoreInterruptedServiceReconnect(keepAliveAppCtx!!)
                        checkAndRepairPermissionsIfNeeded(keepAliveAppCtx, false)
                    }
                } catch (ignored: Throwable) {}

                KEEP_ALIVE_HANDLER.postDelayed(this, KEEP_ALIVE_INTERVAL_MS)
            }
        }

    private val CHECK_DISCONNECTED_SERVICE = Runnable {
        serviceCheckScheduled = false
        val c = keepAliveAppCtx
        if (
            (c == null ||
                !shouldAutoRepairAccessibility(c) ||
                setupGrantInProgress ||
                serviceReconnectInProgress)
        )
            return@Runnable
        if (PowerService.instance != null) {
            serviceReconnectAttempts = 0
            return@Runnable
        }
        if (!ButtonMapper.isServiceEnabled(c)) return@Runnable

        val now = android.os.SystemClock.elapsedRealtime()
        if (
            (serviceReconnectAttempts >= SERVICE_RECONNECT_MAX_ATTEMPTS ||
                ((lastServiceReconnectMs != 0L &&
                    now - lastServiceReconnectMs < SERVICE_RECONNECT_COOLDOWN_MS)))
        )
            return@Runnable
        serviceReconnectAttempts++
        lastServiceReconnectMs = now

        if (!hasWriteSecureSettings(c)) {
            if (getAdbMode(c) == ADB_MODE_SECURE_CLOSE || !isPaired(c)) {
                android.util.Log.w(
                    "tvOSLauncher",
                    "Cannot reconnect accessibility service: WRITE_SECURE_SETTINGS unavailable",
                )
                return@Runnable
            }
            repairAccessibilityOnly(
                c,
                { success, message ->
                    KEEP_ALIVE_HANDLER.post({
                        if (!success || !hasWriteSecureSettings(c)) {
                            android.util.Log.w(
                                "tvOSLauncher",
                                "Cannot grant permission for accessibility reconnect: " + message!!,
                            )
                            return@post
                        }
                        reconnectDisconnectedService(c)
                    })
                },
            )
            return@Runnable
        }
        reconnectDisconnectedService(c)
    }

    val isAdbPortCurrentlyOpen: Boolean
        get() {
            return isAdbPortCurrentlyOpen(keepAliveAppCtx)
        }

    @Volatile private var cachedKeyPair: KeyPair? = null

    fun interface Callback {
        fun onResult(success: Boolean, message: String?)
    }

    fun interface VolumeKeyListener {
        fun onVolumeKey(dir: Int, down: Boolean, isRepeat: Boolean)
    }

    fun interface BooleanSupplier {
        fun asBoolean(): Boolean
    }

    fun getActiveAdbPort(c: Context?): Int {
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

    private fun saveActiveAdbPort(c: Context?, port: Int) {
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

    private fun getCandidateAdbPorts(c: Context?): List<Int?> {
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

    private fun readSystemPropertyInt(key: String?): Int {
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

    private fun scanProcListeningPorts(): List<Int?> {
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

    fun resolveOpenPort(c: Context?, host: String?, timeoutMs: Int): Int {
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

    fun isPaired(c: Context?): Boolean {
        if (c == null) return false
        if (getAdbMode(c) == ADB_MODE_WIFI) {
            return AdbWifi.isWifiPaired(c)
        }
        return c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!.getBoolean(
            "paired",
            false,
        )
    }

    fun setPairedPublic(c: Context?, `val`: Boolean) {
        setPaired(c, `val`)
    }

    private fun setPaired(c: Context?, `val`: Boolean) {
        if (c == null) return
        c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
            .edit()!!
            .putBoolean("paired", `val`)!!
            .apply()
    }

    fun getAdbMode(c: Context?): Int {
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

    fun getAdbModeLabel(c: Context?): String? {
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

    fun setAdbMode(c: Context?, mode: Int) {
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

    fun isIntentionalRevokeActive(c: Context?): Boolean {
        if (c == null) return false
        return c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!.getBoolean(
            "intentional_revoke",
            false,
        )
    }

    fun setIntentionalRevokeActive(c: Context?, `val`: Boolean) {
        if (c == null) return
        c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
            .edit()!!
            .putBoolean("intentional_revoke", `val`)!!
            .apply()
    }

    fun hasWriteSecureSettings(c: Context?): Boolean {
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
    fun isKeepAliveEnabled(c: Context?): Boolean {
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

    fun shouldAutoRepairAccessibility(c: Context?): Boolean {
        if (c == null || isIntentionalRevokeActive(c)) return false
        return isKeepAliveEnabled(c)
    }

    fun setKeepAliveEnabled(c: Context?, enabled: Boolean) {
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

    fun ensureKeepAliveWatchdog(c: Context?) {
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

    fun onAccessibilityServiceConnected() {
        serviceReconnectAttempts = 0
        if (serviceCheckScheduled) {
            KEEP_ALIVE_HANDLER.removeCallbacks(CHECK_DISCONNECTED_SERVICE)
            serviceCheckScheduled = false
        }
    }

    private fun registerAccessibilityObserverIfNeeded(appCtx: Context?) {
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

    fun scheduleKeepAliveRepair(c: Context?, delayMs: Long) {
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
    fun hasConflictingAccessibilityService(c: Context?): Boolean {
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

    fun buildCleanAccessibilityServicesList(c: Context, existingAcc: String?): String {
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
    fun repairPermissionsViaSecureSettings(c: Context?): Boolean {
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
    fun needsPermissionRepair(c: Context?): Boolean {
        if (c == null || isIntentionalRevokeActive(c)) return false
        if (!ButtonMapper.isServiceEnabled(c) || hasConflictingAccessibilityService(c)) {
            return true
        }
        return false
    }

    private fun reconnectDisconnectedService(c: Context?) {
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

    private fun clearPendingServiceReconnect(c: Context) {
        if (
            !c.getSharedPreferences("adb_state", Context.MODE_PRIVATE)!!
                .edit()!!
                .remove("accessibility_reconnect_pending")!!
                .commit()
        ) {
            android.util.Log.e("tvOSLauncher", "Cannot clear accessibility reconnect state")
        }
    }

    private fun restoreInterruptedServiceReconnect(c: Context) {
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

    fun checkAndRepairPermissionsIfNeeded(c: Context?, forceNow: Boolean) {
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

    private fun repairAccessibilityOnly(c: Context?, cb: Callback?) {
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

    /**
     * Streams `getevent -l` over a persistent LocalAdb shell session to detect hardware/IR/BT
     * KEY_VOLUMEUP / KEY_VOLUMEDOWN press, release, and repeat states in real time. Required on
     * Android TV because PhoneWindowManager intercepts volume keys before
     * AccessibilityService.onKeyEvent, while AccessibilityService key filtering disables Android's
     * default volume repeat in InputDispatcher.
     */
    fun watchVolumeKeys(c: Context?, listener: VolumeKeyListener?, shouldRun: BooleanSupplier) {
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

    fun hasDumpPermission(c: Context?): Boolean {
        if (c == null) return false
        try {
            return (c.checkSelfPermission(android.Manifest.permission.DUMP) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED)
        } catch (t: Throwable) {
            return false
        }
    }

    fun hasVolumeLongPressPermission(c: Context?): Boolean {
        if (c == null) return false
        try {
            return (c.checkSelfPermission(
                "android.permission.SET_VOLUME_KEY_LONG_PRESS_LISTENER"
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        } catch (t: Throwable) {
            return false
        }
    }

    fun grantVolumeLongPressPermissionIfNeeded(c: Context?, onGranted: Runnable?) {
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

    fun probePortAsync(c: Context?, onDone: Runnable?) {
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

    fun getStatusLabel(c: Context?): String? {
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

    fun isUsbAdbSettingEnabled(c: Context?): Boolean {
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

    fun isAdbSettingEnabled(c: Context?): Boolean {
        if (c != null && getAdbMode(c) == ADB_MODE_WIFI) {
            return AdbWifi.isWirelessDebuggingSettingEnabled(c)
        }
        return isUsbAdbSettingEnabled(c)
    }

    fun isPortOpen(host: String?, port: Int, timeoutMs: Int): Boolean {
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

    fun localLanIp(): String? {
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

    /**
     * Closes ADB after granting WRITE_SECURE_SETTINGS, DUMP, and
     * SET_VOLUME_KEY_LONG_PRESS_LISTENER, switches to Secure Mode, and verifies the ADB port is
     * closed.
     */
    fun closeAdbPort(c: Context?, cb: Callback?) {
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
    fun enableAdbPort(c: Context?, cb: Callback?) {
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

    fun grantAllPermissions(c: Context?, cb: Callback?) {
        grantAllPermissions(c, c != null && getAdbMode(c) == ADB_MODE_SECURE_CLOSE, cb)
    }

    fun grantAllPermissions(c: Context?, closeAdbAfter: Boolean, cb: Callback?) {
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

    fun setDefaultLauncherViaAdb(c: Context?, cb: Callback?) {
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

    /**
     * Revokes Device Admin, Accessibility, Notification Listener, and Default Home cleanly so the
     * user can uninstall the app on any TV without crashing the app process or locking out ADB on
     * Android 9.
     */
    fun revokeAllPermissions(c: Context?, cb: Callback?) {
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

    fun forceStopPackagesAsync(c: Context?, pkgs: List<String?>?) {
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

    fun startActivityViaAdbAsync(c: Context?, pkg: String?, cls: String?): Boolean {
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

    fun sendKeyEventViaAdbAsync(c: Context?, keyCode: Int): Boolean {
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

    fun sendLongPressKeyEventViaAdbAsync(c: Context?, keyCode: Int): Boolean {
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
     * Executes a power command (such as `svc power reboot` or `svc power shutdown`) asynchronously
     * over paired Local ADB when not in Secure Close mode.
     */
    fun runPowerCommandViaAdbAsync(c: Context?, shellCmd: String?): Boolean {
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

    fun interface BatchProgressListener {
        fun onStep(index: Int, total: Int, cmd: String?, output: String?)
    }

    @Throws(Exception::class)
    fun execShellOutput(c: Context?, shellCmd: String?): String? {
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
    fun execShellSequential(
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

    fun isAdbPortCurrentlyOpen(c: Context?): Boolean {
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

    class AdbInstallResult
    private constructor(val success: Boolean, val code: String?, detail: String?) {
        val detail: String?

        init {
            this.detail = if (detail == null) "" else detail
        }

        companion object {
            val CODE_OK = "OK"
            val CODE_PORT_CLOSED = "PORT_CLOSED"
            val CODE_WIFI_UNAVAILABLE = "WIFI_UNAVAILABLE"
            val CODE_AUTH_REQUIRED = "AUTH_REQUIRED"
            val CODE_BLOCKED = "BLOCKED"
            val CODE_FAILED = "FAILED"

            fun ok(): AdbInstallResult {
                return AdbInstallResult(true, CODE_OK, "")
            }

            fun fail(code: String?, detail: String?): AdbInstallResult {
                return AdbInstallResult(false, code, detail)
            }
        }
    }

    fun installApkViaAdb(c: Context?, apkFile: File?): Boolean {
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
    fun installApkViaAdbDetailed(c: Context?, apkFile: File?): AdbInstallResult {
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

    private fun shellSingleQuote(s: String?): String {
        if (s == null) return "''"
        return "'" + s.replace("'", "'\\''") + "'"
    }

    @Throws(Exception::class)
    private fun createAdbInstallSession(
        `in`: DataInputStream?,
        out: OutputStream?,
        nextLocalId: IntArray,
    ): Array<String?> {
        val out1 = runSingleShellStream(`in`, out, nextLocalId[0]++, "pm install-create -r 2>&1")
        var sid: String? = extractSessionId(out1)
        if (!sid!!.isEmpty()) {
            return arrayOf<String?>(sid, out1)
        }
        val out2 =
            runSingleShellStream(`in`, out, nextLocalId[0]++, "cmd package install-create -r 2>&1")
        sid = extractSessionId(out2)
        if (!sid.isEmpty()) {
            return arrayOf<String?>(sid, out2)
        }
        val err =
            if (!out2.trim({ it <= ' ' }).isEmpty()) out2.trim({ it <= ' ' })
            else out1.trim({ it <= ' ' })
        return arrayOf<String?>("", err)
    }

    @Throws(Exception::class)
    private fun runSingleShellStream(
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
    private fun runExecWriteStream(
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

    private fun extractCommitOutput(rawOut: String?): String {
        if (rawOut == null) return ""
        val idx = rawOut.indexOf("COMMIT_OUT:")
        if (idx >= 0) {
            return rawOut.substring(idx + "COMMIT_OUT:".length).trim({ it <= ' ' })
        }
        return rawOut.trim({ it <= ' ' })
    }

    private fun classifyAdbInstallFailure(raw: String?): AdbInstallResult {
        val s =
            if (raw == null) "" else raw.replace('\r', ' ').replace('\n', ' ').trim({ it <= ' ' })
        var tag: String? = s
        val bOpen = s.indexOf('[')
        val bClose = if (bOpen >= 0) s.indexOf(']', bOpen + 1) else -1
        if (bOpen >= 0 && bClose > bOpen + 1) {
            tag = s.substring(bOpen + 1, bClose).trim({ it <= ' ' })
        } else if (tag!!.length > 90) {
            tag = tag.substring(0, 90).trim({ it <= ' ' }) + "…"
        }
        val upper = s.toUpperCase(java.util.Locale.US)
        if (
            (upper.contains("USER_RESTRICTED") ||
                upper.contains("VERIFICATION_FAILURE") ||
                upper.contains("BLOCKED") ||
                upper.contains("SECURITYEXCEPTION") ||
                upper.contains("DISALLOWED") ||
                upper.contains("PERMISSION"))
        ) {
            return AdbInstallResult.fail(
                AdbInstallResult.CODE_BLOCKED,
                if (tag.isEmpty()) "INSTALL_FAILED_USER_RESTRICTED" else tag,
            )
        }
        return AdbInstallResult.fail(
            AdbInstallResult.CODE_FAILED,
            if (tag.isEmpty()) "INSTALL_FAILED" else tag,
        )
    }

    private fun extractSessionId(pmCreateOutput: String?): String {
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
    private fun runShellCommand(c: Context?, host: String?, port: Int, shellCmd: String?) {
        runShellCommandOutput(c, host, port, shellCmd)
    }

    @Throws(Exception::class)
    private fun runShellCommandOutput(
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
    private fun runShellCommandsOnHost(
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

    private class Packet {
        var command: Int = 0
        var arg0: Int = 0
        var arg1: Int = 0
        var data: ByteArray? = null
    }

    @Throws(Exception::class)
    private fun sendPacket(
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
    private fun readPacket(`in`: DataInputStream): Packet {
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
    private fun signToken(privKey: RSAPrivateKey?, token: ByteArray): ByteArray? {
        val digestInfo = ByteArray(SHA1_DIGEST_INFO_PREFIX.size + token.size)
        System.arraycopy(SHA1_DIGEST_INFO_PREFIX, 0, digestInfo, 0, SHA1_DIGEST_INFO_PREFIX.size)
        System.arraycopy(token, 0, digestInfo, SHA1_DIGEST_INFO_PREFIX.size, token.size)
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher!!.init(Cipher.ENCRYPT_MODE, privKey)
        return cipher.doFinal(digestInfo)
    }

    /**
     * Encodes an RSAPublicKey into Android's 524-byte RSAPublicKey struct (Base64 + "
     * tvoslauncher@tv\0").
     */
    fun encodeAndroidRsaPublicKey(pub: RSAPublicKey): ByteArray? {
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

    private fun toLittleEndian256(`val`: BigInteger): ByteArray {
        val be = `val`.toByteArray()
        val le = ByteArray(256)
        val srcEnd = be!!.size
        val copyLen = Math.min(256, srcEnd)
        for (i in 0 until copyLen) {
            le[i] = be[srcEnd - 1 - i]
        }
        return le
    }

    @Synchronized
    @Throws(Exception::class)
    fun getOrCreateKeyPair(c: Context?): KeyPair? {
        if (cachedKeyPair != null) return cachedKeyPair
        val privFile = File(c!!.getFilesDir(), "adb_rsa.priv")
        val pubFile = File(c.getFilesDir(), "adb_rsa.pub")
        if (privFile.exists() && pubFile.exists()) {
            try {
                val privBytes = readAll(privFile)
                val pubBytes = readAll(pubFile)
                val kf = KeyFactory.getInstance("RSA")
                cachedKeyPair =
                    KeyPair(
                        kf!!.generatePublic(X509EncodedKeySpec(pubBytes)),
                        kf.generatePrivate(PKCS8EncodedKeySpec(privBytes)),
                    )
                return cachedKeyPair
            } catch (ignored: Exception) {}
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg!!.initialize(2048)
        val kp = kpg.generateKeyPair()
        FileOutputStream(privFile).use({ fos -> fos.write(kp!!.getPrivate()!!.getEncoded()) })
        FileOutputStream(pubFile).use({ fos -> fos.write(kp!!.getPublic()!!.getEncoded()) })
        cachedKeyPair = kp
        return kp
    }

    @Throws(Exception::class)
    private fun readAll(f: File): ByteArray {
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
}
