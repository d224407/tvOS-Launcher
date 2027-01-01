package com.techgenius.tvoslauncher.adb

import android.content.Context
import android.provider.Settings
import android.util.Base64
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.service.ButtonMapper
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
    internal val A_CNXN = 0x4e584e43
    internal val A_AUTH = 0x48545541
    internal val A_STLS = 0x534c5453
    internal val A_OPEN = 0x4e45504f
    internal val A_OKAY = 0x59414b4f
    internal val A_CLSE = 0x45534c43
    internal val A_WRTE = 0x45545257

    internal val A_VERSION = 0x01000000
    internal val A_STLS_VERSION = 0x01000000
    internal val MAX_PAYLOAD = 4096

    internal val ADB_AUTH_TOKEN = 1
    internal val ADB_AUTH_SIGNATURE = 2
    internal val ADB_AUTH_RSAPUBLICKEY = 3

    // ASN.1 DigestInfo prefix for SHA-1 (15 bytes) + 20-byte SHA-1 token = 35 bytes
    internal val SHA1_DIGEST_INFO_PREFIX =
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
    internal val ADB_SESSION_LOCK = Any()
    @Volatile var setupGrantInProgress = false
    internal val KEEP_ALIVE_HANDLER = android.os.Handler(android.os.Looper.getMainLooper())
    internal var keepAliveAppCtx: Context? = null
    internal var keepAliveWatchdogScheduled = false
    internal var accSettingsObserver: android.database.ContentObserver? = null
    @Volatile internal var repairInProgress = false
    @Volatile internal var lastRepairAttemptMs = 0L
    internal val KEEP_ALIVE_INTERVAL_MS = 60_000L
    internal val REPAIR_COOLDOWN_MS = 2_500L
    internal val SERVICE_CONNECT_GRACE_MS = 15_000L
    internal val SERVICE_RECONNECT_COOLDOWN_MS = 300_000L
    internal val SERVICE_RECONNECT_MAX_ATTEMPTS = 3
    internal var serviceCheckScheduled = false
    internal var serviceReconnectInProgress = false
    internal var serviceReconnectAttempts = 0
    internal var lastServiceReconnectMs = 0L

    internal val KEEP_ALIVE_TICK =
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

    internal val CHECK_DISCONNECTED_SERVICE = Runnable {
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

    @Volatile internal var cachedKeyPair: KeyPair? = null

    fun interface Callback {
        fun onResult(success: Boolean, message: String?)
    }

    fun interface VolumeKeyListener {
        fun onVolumeKey(dir: Int, down: Boolean, isRepeat: Boolean)
    }

    fun interface BooleanSupplier {
        fun asBoolean(): Boolean
    }

    fun interface BatchProgressListener {
        fun onStep(index: Int, total: Int, cmd: String?, output: String?)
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

    internal class Packet {
        var command: Int = 0
        var arg0: Int = 0
        var arg1: Int = 0
        var data: ByteArray? = null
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

}
