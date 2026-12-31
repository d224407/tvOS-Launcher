package com.techgenius.tvoslauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Arrays
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import kotlin.experimental.or

/**
 * Pure-Java Android 11+ ADB Wireless Debugging (ADB WiFi) client:
 * - NSD (mDNS) discovery for _adb-tls-pairing._tcp. and _adb-tls-connect._tcp.
 * - Self-signed X.509v3 certificate generated from LocalAdb's persistent RSA KeyPair
 * - BoringSSL-exact SPAKE2 over Ed25519 + HKDF-SHA256 + AES-128-GCM PeerInfo pairing over TLS 1.3
 * - A_STLS socket upgrade to TLS 1.3 for executing normal ADB commands over Wireless Debugging
 * - Interactive Pairing UI & step-by-step Chromecast with Google TV / Android 14 instructions
 */
object AdbWifi {

    val SERVICE_PAIRING = "_adb-tls-pairing._tcp."
    val SERVICE_CONNECT = "_adb-tls-connect._tcp."

    private val PREF = "adb_state"
    private val KEY_WIFI_PAIRED = "wifi_paired"
    private val KEY_WIFI_HOST = "wifi_host"
    private val KEY_WIFI_CONNECT_PORT = "wifi_connect_port"
    private val KEY_WIFI_GUID = "wifi_guid"

    private val PEER_INFO_SIZE = 8192
    private val PEER_TYPE_RSA_PUB_KEY: Byte = 0
    private val PEER_TYPE_DEVICE_GUID: Byte = 1
    private val PKT_VERSION: Byte = 1
    private val PKT_TYPE_SPAKE2: Byte = 0
    private val PKT_TYPE_PEER_INFO: Byte = 1
    private val TLS_EXPORT_LABEL = "adb-label\u0000"
    private val TLS_EXPORT_LEN = 64

    private val MAIN = Handler(Looper.getMainLooper())
    @Volatile private var cachedCert: X509Certificate? = null

    val isSupported: Boolean
        get() {
            return Build.VERSION.SDK_INT >= 30
        }

    // =========================================================================
    // ALWAYS-ON-TOP ADB WIFI AUTO-PAIR OVERLAY (mDNS PORT + SCREEN CODE READER)
    // =========================================================================

    @Volatile private var sOverlaySession: OverlaySession? = null
    @Volatile private var sOverlayStartedAtMs = 0L

    val isPairingOverlayActive: Boolean
        get() {
            return sOverlaySession != null
        }

    fun interface PairCallback {
        fun onResult(success: Boolean, detail: String?)
    }

    class Endpoint(val host: String?, val port: Int)

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    }

    fun isWifiPaired(c: Context?): Boolean {
        return c != null && prefs(c)!!.getBoolean(KEY_WIFI_PAIRED, false)
    }

    fun setWifiPaired(c: Context?, paired: Boolean) {
        if (c == null) return
        prefs(c)!!.edit()!!.putBoolean(KEY_WIFI_PAIRED, paired)!!.apply()
    }

    fun getSavedWifiHost(c: Context?): String {
        if (c == null) return "127.0.0.1"
        val h = prefs(c)!!.getString(KEY_WIFI_HOST, "")!!.trim({ it <= ' ' })
        return if (h.isEmpty()) "127.0.0.1" else h
    }

    fun getSavedConnectPort(c: Context?): Int {
        if (c == null) return -1
        return prefs(c)!!.getInt(KEY_WIFI_CONNECT_PORT, -1)
    }

    fun saveConnectEndpoint(c: Context?, host: String?, port: Int) {
        if (c == null) return
        val ed = prefs(c)!!.edit()
        if (host != null && !host.trim({ it <= ' ' }).isEmpty())
            ed!!.putString(KEY_WIFI_HOST, host.trim({ it <= ' ' }))
        if (port > 0 && port <= 65535) ed!!.putInt(KEY_WIFI_CONNECT_PORT, port)
        ed!!.apply()
    }

    fun isWirelessDebuggingSettingEnabled(c: Context?): Boolean {
        if (c == null) return false
        try {
            return Settings.Global.getInt(c.getContentResolver(), "adb_wifi_enabled", 0) == 1
        } catch (ignored: Throwable) {
            return false
        }
    }

    // =========================================================================
    // NSD (mDNS) DISCOVERY FOR WIRELESS DEBUGGING CONNECT & PAIRING PORTS
    // =========================================================================

    fun discoverServiceSync(c: Context?, serviceType: String?, timeoutMs: Int): Endpoint? {
        if (c == null || Build.VERSION.SDK_INT < 23) return null
        val nsd: NsdManager?
        try {
            nsd = c.getApplicationContext()!!.getSystemService(Context.NSD_SERVICE) as NsdManager?
        } catch (ignored: Throwable) {
            return null
        }

        if (nsd == null) return null

        val found = arrayOf<Endpoint?>(null)
        val latch = CountDownLatch(1)
        val listener =
            object : NsdManager.DiscoveryListener {
                public override fun onStartDiscoveryFailed(st: String?, err: Int) {
                    latch.countDown()
                }

                public override fun onStopDiscoveryFailed(st: String?, err: Int) {}

                public override fun onDiscoveryStarted(st: String?) {}

                public override fun onDiscoveryStopped(st: String?) {}

                public override fun onServiceLost(info: NsdServiceInfo?) {}

                public override fun onServiceFound(info: NsdServiceInfo?) {
                    if (found[0] != null || info == null) return
                    try {
                        nsd.resolveService(
                            info,
                            object : NsdManager.ResolveListener {
                                public override fun onResolveFailed(
                                    si: NsdServiceInfo?,
                                    err: Int,
                                ) {}

                                public override fun onServiceResolved(si: NsdServiceInfo?) {
                                    if (found[0] != null || si == null) return
                                    val addr = si.getHost()
                                    val port = si.getPort()
                                    if (addr != null && port > 0) {
                                        val ip = addr.getHostAddress()
                                        if (ip != null && !ip.isEmpty()) {
                                            found[0] = Endpoint(ip, port)
                                            latch.countDown()
                                        }
                                    }
                                }
                            },
                        )
                    } catch (ignored: Throwable) {}
                }
            }

        try {
            nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
            latch.await(Math.max(400, timeoutMs).toLong(), TimeUnit.MILLISECONDS)
        } catch (ignored: Throwable) {} finally {
            try {
                nsd.stopServiceDiscovery(listener)
            } catch (ignored: Throwable) {}
        }
        return found[0]
    }

    /**
     * Resolves an active Wireless Debugging connect endpoint (host + dynamic TLS port):
     * 1) Saved connect port on 127.0.0.1 / saved host (fast TCP probe)
     * 2) Live mDNS discovery of _adb-tls-connect._tcp.
     */
    fun resolveConnectEndpoint(c: Context?, probeTimeoutMs: Int): Endpoint? {
        if (c == null) return null
        val savedPort = getSavedConnectPort(c)
        val savedHost = getSavedWifiHost(c)
        if (savedPort > 0) {
            if (isTcpOpen("127.0.0.1", savedPort, probeTimeoutMs)) {
                return Endpoint("127.0.0.1", savedPort)
            }
            if ("127.0.0.1" != savedHost && isTcpOpen(savedHost, savedPort, probeTimeoutMs)) {
                return Endpoint(savedHost, savedPort)
            }
        }
        val discovered = discoverServiceSync(c, SERVICE_CONNECT, 1800)
        if (discovered != null && discovered.port > 0) {
            val hostToUse =
                if (isTcpOpen("127.0.0.1", discovered.port, probeTimeoutMs)) "127.0.0.1"
                else discovered.host
            saveConnectEndpoint(c, hostToUse, discovered.port)
            return Endpoint(hostToUse, discovered.port)
        }
        return null
    }

    private fun isTcpOpen(host: String?, port: Int, timeoutMs: Int): Boolean {
        if (host == null || host.isEmpty() || port <= 0) return false
        try {
            Socket()
                .use({ s ->
                    s.connect(InetSocketAddress(host, port), Math.max(200, timeoutMs))
                    return true
                })
        } catch (ignored: Throwable) {
            return false
        }
    }

    // =========================================================================
    // TLS 1.3 CONTEXT & SELF-SIGNED X.509v3 CERTIFICATE (PURE JAVA DER)
    // =========================================================================

    @Synchronized
    @Throws(Exception::class)
    fun getOrCreateCert(kp: KeyPair?): X509Certificate? {
        if (cachedCert != null) return cachedCert
        val tbs = buildTbsCertificate(kp)
        val sig = Signature.getInstance("SHA256withRSA")
        sig!!.initSign(kp!!.getPrivate())
        sig.update(tbs)
        val sigBytes = sig.sign()

        val certSeq = ByteArrayOutputStream()
        certSeq.write(tbs)
        certSeq.write(
            derSeq(
                derOid(
                    byteArrayOf(
                        0x2a,
                        0x86.toByte(),
                        0x48,
                        0x86.toByte(),
                        0xf7.toByte(),
                        0x0d,
                        0x01,
                        0x01,
                        0x0b,
                    )
                ),
                byteArrayOf(0x05, 0x00),
            )
        ) // sha256WithRSAEncryption + NULL
        certSeq.write(derBitString(sigBytes!!))
        val der = derTag(0x30, certSeq.toByteArray())

        val cf = CertificateFactory.getInstance("X.509")
        cachedCert = cf!!.generateCertificate(ByteArrayInputStream(der)) as X509Certificate?
        return cachedCert
    }

    @Throws(Exception::class)
    private fun buildTbsCertificate(kp: KeyPair?): ByteArray {
        val tbs = ByteArrayOutputStream()
        // [0] EXPLICIT Version v3 (2)
        tbs.write(derTag(0xA0, derInt(BigInteger.valueOf(2))))
        // Serial number (positive random 64-bit)
        val ser = ByteArray(8)
        SecureRandom().nextBytes(ser)
        ser[0] = (ser[0].toInt() and 0x7F).toByte()
        if (ser[0].toInt() == 0) ser[0] = 1
        tbs.write(derInt(BigInteger(1, ser)))
        // Signature Algorithm: sha256WithRSAEncryption
        tbs.write(
            derSeq(
                derOid(
                    byteArrayOf(
                        0x2a,
                        0x86.toByte(),
                        0x48,
                        0x86.toByte(),
                        0xf7.toByte(),
                        0x0d,
                        0x01,
                        0x01,
                        0x0b,
                    )
                ),
                byteArrayOf(0x05, 0x00),
            )
        )
        // Issuer & Subject: CN=tvOS Launcher
        val cnAttr =
            derSeq(
                derOid(byteArrayOf(0x55, 0x04, 0x03)),
                derTag(0x0C, "tvOS Launcher".toByteArray(StandardCharsets.UTF_8)),
            )
        val name = derSeq(derTag(0x31, cnAttr))
        tbs.write(name) // Issuer
        // Validity: 2020-01-01 to 2049-12-31 (UTCTime)
        tbs.write(
            derSeq(
                derTag(0x17, "200101000000Z".toByteArray(StandardCharsets.US_ASCII)),
                derTag(0x17, "491231235959Z".toByteArray(StandardCharsets.US_ASCII)),
            )
        )
        tbs.write(name) // Subject
        // SubjectPublicKeyInfo (already valid DER from Java RSAPublicKey.getEncoded())
        tbs.write(kp!!.getPublic()!!.getEncoded())
        return derTag(0x30, tbs.toByteArray())
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        if (len < 128) {
            out.write(len)
        } else if (len < 256) {
            out.write(0x81)
            out.write(len)
        } else if (len < 65536) {
            out.write(0x82)
            out.write((len.ushr(8)) and 0xFF)
            out.write(len and 0xFF)
        } else {
            out.write(0x83)
            out.write((len.ushr(16)) and 0xFF)
            out.write((len.ushr(8)) and 0xFF)
            out.write(len and 0xFF)
        }
        out.write(content, 0, content.size)
        return out.toByteArray()
    }

    @Throws(Exception::class)
    private fun derSeq(vararg parts: ByteArray?): ByteArray {
        val b = ByteArrayOutputStream()
        for (p in parts) b.write(p)
        return derTag(0x30, b.toByteArray())
    }

    private fun derOid(oidBytes: ByteArray?): ByteArray {
        return derTag(0x06, oidBytes!!)
    }

    private fun derInt(v: BigInteger): ByteArray {
        return derTag(0x02, v.toByteArray()!!)
    }

    private fun derBitString(bytes: ByteArray): ByteArray {
        val content = ByteArray(bytes.size + 1)
        content[0] = 0 // 0 unused bits
        System.arraycopy(bytes, 0, content, 1, bytes.size)
        return derTag(0x03, content)
    }

    @Throws(Exception::class)
    fun buildAdbSslContext(kp: KeyPair?): SSLContext {
        val cert = getOrCreateCert(kp)
        val chain = arrayOf<X509Certificate?>(cert)

        val km =
            object : X509ExtendedKeyManager() {
                public override fun getClientAliases(
                    keyType: String?,
                    issuers: Array<Principal?>?,
                ): Array<String?> {
                    return arrayOf<String?>("adb")
                }

                public override fun chooseClientAlias(
                    keyType: Array<String?>?,
                    issuers: Array<Principal?>?,
                    socket: Socket?,
                ): String {
                    return "adb"
                }

                public override fun getServerAliases(
                    keyType: String?,
                    issuers: Array<Principal?>?,
                ): Array<String?>? {
                    return null
                }

                public override fun chooseServerAlias(
                    keyType: String?,
                    issuers: Array<Principal?>?,
                    socket: Socket?,
                ): String? {
                    return null
                }

                public override fun getCertificateChain(alias: String?): Array<X509Certificate?> {
                    return chain
                }

                public override fun getPrivateKey(alias: String?): PrivateKey {
                    return kp!!.getPrivate()
                }
            }

        val tm =
            object : X509TrustManager {
                public override fun checkClientTrusted(
                    c: Array<X509Certificate?>?,
                    authType: String?,
                ) {}

                public override fun checkServerTrusted(
                    c: Array<X509Certificate?>?,
                    authType: String?,
                ) {}

                public override fun getAcceptedIssuers(): Array<X509Certificate?> {
                    return arrayOfNulls<X509Certificate?>(0)
                }
            }

        var ctx: SSLContext?
        try {
            ctx = SSLContext.getInstance("TLSv1.3")
        } catch (ignored: Throwable) {
            ctx = SSLContext.getInstance("TLS")
        }

        ctx!!.init(arrayOf<KeyManager?>(km), arrayOf<TrustManager?>(tm), SecureRandom())
        return ctx
    }

    /** Upgrades an open plain TCP socket to TLS 1.3 after the ADB A_STLS handshake. */
    @Throws(Exception::class)
    fun upgradeSocketToTls(
        kp: KeyPair?,
        plainSocket: Socket?,
        host: String?,
        port: Int,
    ): SSLSocket {
        val ctx = buildAdbSslContext(kp)
        val ssl = ctx.getSocketFactory()!!.createSocket(plainSocket, host, port, true) as SSLSocket?
        ssl!!.setUseClientMode(true)
        try {
            ssl.setEnabledProtocols(arrayOf<String?>("TLSv1.3"))
        } catch (ignored: Throwable) {
            // Fall back to default enabled protocols if TLSv1.3 string differs
        }

        ssl.startHandshake()
        return ssl
    }

    /**
     * Exports 64-byte RFC 5705 TLS keying material with label "adb-label\0" (API 31+ SDK / API 30
     * Conscrypt).
     */
    @Throws(Exception::class)
    private fun exportAdbKeyingMaterial(sock: SSLSocket?): ByteArray {
        if (Build.VERSION.SDK_INT >= 31) {
            val res =
                Api31SslHelper.exportKeyingMaterial(sock, TLS_EXPORT_LABEL, null, TLS_EXPORT_LEN)
            if (res != null && res.size == TLS_EXPORT_LEN) return res
        }
        // Fallback for Android 11 (API 30) via Conscrypt
        val classNames =
            arrayOf<String?>("com.android.org.conscrypt.Conscrypt", "org.conscrypt.Conscrypt")
        for (cn in classNames) {
            try {
                val cls = Class.forName(cn!!)
                val m =
                    cls.getMethod(
                        "exportKeyingMaterial",
                        SSLSocket::class.java,
                        String::class.java,
                        ByteArray::class.java,
                        Int::class.javaPrimitiveType,
                    )
                val r = m.invoke(null, sock, TLS_EXPORT_LABEL, null, TLS_EXPORT_LEN)
                if (r is ByteArray && (r as ByteArray).size == TLS_EXPORT_LEN) {
                    return (r as ByteArray?)!!
                }
            } catch (ignored: Throwable) {}
        }
        throw Exception("TLS exportKeyingMaterial requires Android 11+")
    }

    private object Api31SslHelper {
        @Throws(Exception::class)
        fun exportKeyingMaterial(
            s: SSLSocket?,
            label: String?,
            ctx: ByteArray?,
            len: Int,
        ): ByteArray? {
            if (Build.VERSION.SDK_INT >= 31) {
                return android.net.ssl.SSLSockets.exportKeyingMaterial(s!!, label!!, ctx, len)
            }
            return null
        }
    }

    // =========================================================================
    // BORINGSSL-EXACT SPAKE2 ON ED25519 + HKDF-SHA256 + AES-128-GCM
    // =========================================================================

    private class Ed25519Spake2 @Throws(Exception::class) constructor(password: ByteArray?) {

        private val privateKey: BigInteger?
        private val passwordScalar: BigInteger?
        private val passwordHash: ByteArray?
        val myMsg: ByteArray?

        init {
            val rand = ByteArray(64)
            SecureRandom().nextBytes(rand)
            // x25519_sc_reduce + left_shift_3
            this.privateKey = fromLittleEndianUnsigned(rand).mod(L).shiftLeft(3)

            val sha512 = MessageDigest.getInstance("SHA-512")
            this.passwordHash = sha512.digest(password!!)
            var w: BigInteger? = fromLittleEndianUnsigned(this.passwordHash!!).mod(L)
            // BoringSSL password_scalar multiple-of-8 cofactor clearing hack (spake25519.cc lines
            // 409-431)
            if (w!!.testBit(0)) w = w.add(L)
            if (w!!.testBit(1)) w = w.add(L.shiftLeft(1))
            if (w!!.testBit(2)) w = w.add(L.shiftLeft(2))
            this.passwordScalar = w

            // P* = privateKey * B + passwordScalar * M
            val p = BASE.mul(this.privateKey!!)
            val mask = POINT_M.mul(this.passwordScalar!!)
            this.myMsg = p!!.add(mask!!).toBytes()
        }

        @Throws(Exception::class)
        fun processServerMsg(theirMsg: ByteArray?): ByteArray {
            if (theirMsg == null || theirMsg.size != 32) {
                throw Exception("Invalid SPAKE2 message size")
            }
            val qStar = Pt.fromBytes(theirMsg)
            if (qStar == null) {
                throw Exception("Invalid Ed25519 point from server")
            }
            val peersMask = POINT_N.mul(this.passwordScalar!!)
            val q = qStar.add(peersMask!!.negate())
            val dhShared = q.mul(this.privateKey!!)!!.toBytes()

            val sha512 = MessageDigest.getInstance("SHA-512")
            updateLenPrefixed(sha512, CLIENT_NAME)
            updateLenPrefixed(sha512, SERVER_NAME)
            updateLenPrefixed(sha512, myMsg!!)
            updateLenPrefixed(sha512, theirMsg)
            updateLenPrefixed(sha512, dhShared)
            updateLenPrefixed(sha512, passwordHash!!)
            return sha512.digest()
        }

        private class Pt(
            val x: BigInteger?,
            val y: BigInteger?,
            val z: BigInteger?,
            val t: BigInteger?,
        ) {

            fun negate(): Pt {
                return Pt(P.subtract(x!!).mod(P), y, z, P.subtract(t!!).mod(P))
            }

            fun add(o: Pt): Pt {
                val a = y!!.subtract(x!!).multiply(o.y!!.subtract(o.x!!)).mod(P)
                val b = y.add(x).multiply(o.y.add(o.x)).mod(P)
                val c = D2.multiply(t!!).multiply(o.t!!).mod(P)
                val d = z!!.multiply(o.z!!).shiftLeft(1).mod(P)
                val e = b.subtract(a).mod(P)
                val f = d.subtract(c).mod(P)
                val g = d.add(c).mod(P)
                val h = b.add(a).mod(P)
                return Pt(
                    e.multiply(f).mod(P),
                    g.multiply(h).mod(P),
                    f.multiply(g).mod(P),
                    e.multiply(h).mod(P),
                )
            }

            fun mul(k: BigInteger): Pt? {
                var res: Pt? = IDENTITY
                var base: Pt? = this
                val bits = k.bitLength()
                for (i in 0 until bits) {
                    if (k.testBit(i)) res = res!!.add(base!!)
                    base = base!!.add(base)
                }
                return res
            }

            fun toBytes(): ByteArray {
                val zInv = z!!.modInverse(P)
                val ax = x!!.multiply(zInv).mod(P)
                val ay = y!!.multiply(zInv).mod(P)
                val be = ay.toByteArray()
                val le = ByteArray(32)
                val n = Math.min(32, be!!.size)
                for (i in 0 until n) le[i] = be[be.size - 1 - i]
                if (ax.testBit(0)) le[31] = le[31] or 0x80.toByte()
                return le
            }

            companion object {
                val IDENTITY = Pt(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

                fun fromAffine(ax: BigInteger, ay: BigInteger): Pt {
                    return Pt(ax.mod(P), ay.mod(P), BigInteger.ONE, ax.multiply(ay).mod(P))
                }

                fun fromBytes(enc: ByteArray?): Pt? {
                    val copy = Arrays.copyOf(enc!!, 32)
                    val sign = (copy[31].toInt().ushr(7)) and 1
                    copy[31] = (copy[31].toInt() and 0x7F).toByte()
                    val ay = fromLittleEndianUnsigned(copy)
                    if (ay.compareTo(P) >= 0) return null
                    val y2 = ay.multiply(ay).mod(P)
                    val u = y2.subtract(BigInteger.ONE).mod(P)
                    val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
                    val v3 = v.multiply(v).mod(P).multiply(v).mod(P)
                    val v7 = v3.multiply(v3).mod(P).multiply(v).mod(P)
                    var ax: BigInteger? =
                        u.multiply(v3)
                            .mod(P)
                            .multiply(u.multiply(v7).mod(P).modPow(EXP_P5_8, P))
                            .mod(P)
                    val vx2 = v.multiply(ax!!).mod(P).multiply(ax).mod(P)
                    if (vx2 != u) {
                        if (vx2 == P.subtract(u).mod(P)) {
                            ax = ax.multiply(SQRT_M1).mod(P)
                        } else {
                            return null
                        }
                    }
                    if (ax!!.signum() == 0 && sign == 1) return null
                    if ((if (ax.testBit(0)) 1 else 0) != sign) {
                        ax = P.subtract(ax).mod(P)
                    }
                    return fromAffine(ax!!, ay)
                }
            }
        }

        companion object {
            private val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
            private val L =
                BigInteger.ONE.shiftLeft(252)
                    .add(BigInteger("27742317777372353535851937790883648493"))
            private val D =
                BigInteger.valueOf(-121665)
                    .multiply(BigInteger.valueOf(121666).modInverse(P))
                    .mod(P)
            private val D2 = D.shiftLeft(1).mod(P)
            private val SQRT_M1 =
                BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
            private val EXP_P5_8 = P.subtract(BigInteger.valueOf(5)).shiftRight(3)

            // Ed25519 base point B
            private val BASE =
                Pt.fromAffine(
                    BigInteger(
                        "15112221349535400772501151409588531511454012693041857206046113283949847762202"
                    ),
                    BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P),
                )

            // BoringSSL SPAKE2 M & N points (verbatim from BoringSSL
            // crypto/curve25519/spake25519.cc)
            private val POINT_M =
                Pt.fromAffine(
                    BigInteger(
                        "31406539342727633121250288103050113562375374900226415211311216773867585644232"
                    ),
                    BigInteger(
                        "21177308356423958466833845032658859666296341766942662650232962324899758529114"
                    ),
                )
            private val POINT_N =
                Pt.fromAffine(
                    BigInteger(
                        "49918732221787544735331783592030787422991506689877079631459872391322455579424"
                    ),
                    BigInteger(
                        "54629554431565467720832445949441049581317094546788069926228343916274969994000"
                    ),
                )

            // Exact C++ sizeof() byte arrays INCLUDING trailing NUL terminator (adb
            // pairing_auth.cpp)
            private val CLIENT_NAME = "adb pair client\u0000".toByteArray(StandardCharsets.US_ASCII)
            private val SERVER_NAME = "adb pair server\u0000".toByteArray(StandardCharsets.US_ASCII)

            private fun updateLenPrefixed(md: MessageDigest?, data: ByteArray) {
                val lenLe = ByteArray(8)
                var l = data.size.toLong()
                for (i in 0..7) {
                    lenLe[i] = (l and 0xFF).toByte()
                    l = l ushr 8
                }
                md!!.update(lenLe)
                md.update(data)
            }

            private fun fromLittleEndianUnsigned(le: ByteArray): BigInteger {
                val be = ByteArray(le.size)
                for (i in le.indices) be[i] = le[le.size - 1 - i]
                return BigInteger(1, be)
            }
        }
    }

    @Throws(Exception::class)
    private fun hkdfSha256Aes128Key(ikm: ByteArray?): ByteArray {
        val info = "adb pairing_auth aes-128-gcm key".toByteArray(StandardCharsets.US_ASCII)
        val extract = Mac.getInstance("HmacSHA256")
        extract!!.init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        val prk = extract.doFinal(ikm)

        val expand = Mac.getInstance("HmacSHA256")
        expand!!.init(SecretKeySpec(prk, "HmacSHA256"))
        expand.update(info)
        expand.update(1.toByte())
        val okm = expand.doFinal()
        return Arrays.copyOf(okm!!, 16)
    }

    private fun makeNonce12(seq: Long): ByteArray {
        val nonce = ByteArray(12)
        ByteBuffer.wrap(nonce).order(ByteOrder.LITTLE_ENDIAN!!).putLong(0, seq)
        return nonce
    }

    // =========================================================================
    // WIRELESS DEBUGGING PAIRING (adb pair host:port code)
    // =========================================================================

    fun pairAsync(c: Context?, host: String?, port: Int, pairingCode: String?, cb: PairCallback?) {
        Thread(
                {
                    try {
                        val guid = pairBlocking(c, host, port, pairingCode)
                        if (cb != null) MAIN.post({ cb.onResult(true, guid) })
                    } catch (t: Throwable) {
                        android.util.Log.w(
                            "tvOSLauncher",
                            "ADB WiFi pair failed on " + host + ":" + port,
                            t,
                        )
                        val err = if (t.message != null) t.message else t.javaClass.getSimpleName()
                        if (cb != null) MAIN.post({ cb.onResult(false, err) })
                    }
                },
                "adb-wifi-pair",
            )
            .start()
    }

    @Throws(Exception::class)
    fun pairBlocking(c: Context?, host: String?, port: Int, pairingCode: String?): String {
        if (!isSupported) {
            throw Exception("Wireless Debugging requires Android 11 or newer")
        }
        val cleanCode = if (pairingCode == null) "" else pairingCode.replace(("\\s+").toRegex(), "")
        if (cleanCode.isEmpty()) throw Exception("Empty pairing code")
        if (port <= 0 || port > 65535) throw Exception("Invalid pairing port")
        val targetHost =
            if ((host == null || host.trim({ it <= ' ' }).isEmpty())) "127.0.0.1"
            else host.trim({ it <= ' ' })

        val kp = LocalAdb.getOrCreateKeyPair(c)
        val sslCtx = buildAdbSslContext(kp)

        // Try targetHost first; if TCP connect fails, also try 127.0.0.1 / local LAN IP fallback.
        val candidates: Array<String?>?
        if ("127.0.0.1" == targetHost) {
            val lan = LocalAdb.localLanIp()
            candidates =
                if ((lan != null && !lan.isEmpty() && "127.0.0.1" != lan))
                    arrayOf<String?>("127.0.0.1", lan)
                else arrayOf<String?>("127.0.0.1")
        } else {
            candidates = arrayOf<String?>(targetHost, "127.0.0.1")
        }

        var raw: Socket? = null
        var connectedHost: String? = targetHost
        var lastConnectErr: Exception? = null
        for (cand in candidates) {
            val s = Socket()
            try {
                s.connect(InetSocketAddress(cand, port), 5000)
                raw = s
                connectedHost = cand
                break
            } catch (e: Exception) {
                lastConnectErr = e
                try {
                    s.close()
                } catch (ignored: Throwable) {}
            }
        }
        if (raw == null) {
            throw (if (lastConnectErr != null) lastConnectErr
            else Exception("Could not connect to " + targetHost + ":" + port))
        }

        raw.use({ sock ->
            sock.setTcpNoDelay(true)
            sock.setSoTimeout(15000)

            (sslCtx.getSocketFactory()!!.createSocket(sock, connectedHost, port, true)
                    as SSLSocket?)!!
                .use({ ssl ->
                    ssl.setUseClientMode(true)
                    try {
                        ssl.setEnabledProtocols(arrayOf<String?>("TLSv1.3"))
                    } catch (ignored: Throwable) {}

                    ssl.startHandshake()

                    val exported = exportAdbKeyingMaterial(ssl)
                    val codeBytes = cleanCode.toByteArray(StandardCharsets.UTF_8)
                    val password = ByteArray(codeBytes.size + exported.size)
                    System.arraycopy(codeBytes, 0, password, 0, codeBytes.size)
                    System.arraycopy(exported, 0, password, codeBytes.size, exported.size)

                    val spake = Ed25519Spake2(password)
                    val `in` = DataInputStream(ssl.getInputStream())
                    val out = ssl.getOutputStream()

                    // 1) Exchange SPAKE2_MSG
                    writePairingPacket(out!!, PKT_TYPE_SPAKE2, spake.myMsg!!)
                    val theirSpake = readPairingPacket(`in`, PKT_TYPE_SPAKE2)
                    val spakeKey = spake.processServerMsg(theirSpake)
                    val aesKey = hkdfSha256Aes128Key(spakeKey)
                    val keySpec = SecretKeySpec(aesKey, "AES")

                    // 2) Encrypt & send client PeerInfo (ADB RSA Public Key)
                    val peerInfo = ByteArray(PEER_INFO_SIZE)
                    peerInfo[0] = PEER_TYPE_RSA_PUB_KEY
                    val pubKeyBytes =
                        LocalAdb.encodeAndroidRsaPublicKey((kp!!.getPublic() as RSAPublicKey?)!!)
                    System.arraycopy(
                        pubKeyBytes!!,
                        0,
                        peerInfo,
                        1,
                        Math.min(pubKeyBytes.size, PEER_INFO_SIZE - 2),
                    )

                    val enc = Cipher.getInstance("AES/GCM/NoPadding")
                    enc!!.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, makeNonce12(0L)))
                    val encPeerInfo = enc.doFinal(peerInfo)
                    writePairingPacket(out, PKT_TYPE_PEER_INFO, encPeerInfo!!)

                    // 3) Read & decrypt server PeerInfo (verifies pairing code was right!)
                    val theirEncPeer = readPairingPacket(`in`, PKT_TYPE_PEER_INFO)
                    val dec = Cipher.getInstance("AES/GCM/NoPadding")
                    dec!!.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, makeNonce12(0L)))
                    val theirPeer = dec.doFinal(theirEncPeer)
                    if (theirPeer!!.size != PEER_INFO_SIZE) {
                        throw Exception("Unexpected PeerInfo length: " + theirPeer.size)
                    }
                    if (theirPeer[0] != PEER_TYPE_DEVICE_GUID) {
                        throw Exception("Unexpected PeerInfo type: " + theirPeer[0])
                    }
                    var nul = 1
                    while (nul < theirPeer.size && theirPeer[nul].toInt() != 0) nul++
                    val guid =
                        String(theirPeer, 1, nul - 1, StandardCharsets.UTF_8!!).trim({ it <= ' ' })

                    prefs(c!!)!!
                        .edit()!!
                        .putBoolean(KEY_WIFI_PAIRED, true)!!
                        .putString(KEY_WIFI_HOST, connectedHost)!!
                        .putString(KEY_WIFI_GUID, guid)!!
                        .apply()
                    LocalAdb.setPairedPublic(c, true)
                    return guid
                })
        })
    }

    @Throws(Exception::class)
    private fun writePairingPacket(out: OutputStream, type: Byte, payload: ByteArray) {
        val buf = ByteBuffer.allocate(6 + payload.size).order(ByteOrder.BIG_ENDIAN!!)
        buf.put(PKT_VERSION)
        buf.put(type)
        buf.putInt(payload.size)
        buf.put(payload)
        out.write(buf.array())
        out.flush()
    }

    @Throws(Exception::class)
    private fun readPairingPacket(`in`: DataInputStream, expectedType: Byte): ByteArray {
        val hdr = ByteArray(6)
        `in`.readFully(hdr)
        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.BIG_ENDIAN!!)
        val ver = bb.get()
        val type = bb.get()
        val len = bb.getInt()
        if (ver != PKT_VERSION) throw Exception("Unsupported pairing version: " + ver)
        if (type != expectedType) throw Exception("Unexpected pairing packet type: " + type)
        if (len <= 0 || len > PEER_INFO_SIZE * 2)
            throw Exception("Invalid pairing payload length: " + len)
        val data = ByteArray(len)
        `in`.readFully(data)
        return data
    }

    fun canShowPairingOverlay(c: Context?): Boolean {
        if (PowerService.instance != null) return true
        if (c == null) return false
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c)
    }

    fun dismissPairingOverlay() {
        val s = sOverlaySession
        sOverlaySession = null
        sOverlayStartedAtMs = 0L
        if (s != null) {
            MAIN.post(Runnable({ s.teardown() }))
        }
    }

    fun dismissPairingOverlayIfReturned() {
        if (
            (sOverlaySession != null &&
                sOverlayStartedAtMs > 0L &&
                System.currentTimeMillis() - sOverlayStartedAtMs > 1500L)
        ) {
            dismissPairingOverlay()
        }
    }

    /**
     * Launches an always-on-top floating overlay over Android's Developer Options / Wireless
     * Debugging:
     * - Auto-detects the Pairing Port via mDNS (_adb-tls-pairing._tcp.) and screen IP:Port.
     * - Auto-reads the 6-digit Pairing Code straight off Android's pairing dialog via PowerService
     *   (AccessibilityService) and completes TLS 1.3 / SPAKE2 pairing automatically WITHOUT leaving
     *   the pairing dialog!
     * - If Accessibility isn't active (or OEM blocks window text), automatically pops a compact
     *   D-pad 0-9 keypad right over the pairing screen so the user can enter the 6 digits while
     *   Android's code stays visible on screen.
     */
    fun startPairingOverlay(
        c: Context?,
        onPairedAndGranted: Runnable?,
        openDevOptions: Boolean,
    ): Boolean {
        if (c == null || !isSupported) return false
        dismissPairingOverlay()
        val appCtx = c.getApplicationContext()
        val useAccessibility = PowerService.instance != null
        if (!useAccessibility && Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(appCtx)) {
            return false
        }
        val winCtx = if (useAccessibility) PowerService.instance else appCtx
        val returnActivity =
            if ((c is SetupActivity)) SetupActivity::class.java else SettingsActivity::class.java
        val session =
            OverlaySession(appCtx, winCtx, useAccessibility, returnActivity, onPairedAndGranted)
        if (!session.attach()) {
            return false
        }
        sOverlaySession = session
        sOverlayStartedAtMs = System.currentTimeMillis()
        if (openDevOptions) {
            MAIN.postDelayed({ openDeveloperOptions(appCtx) }, 120)
        }
        return true
    }

    fun openDeveloperOptions(c: Context?) {
        if (c == null) return
        val dev =
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!Suggestions.start(c, dev)) {
            val about =
                Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!Suggestions.start(c, about)) {
                Suggestions.start(
                    c,
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    private class OverlaySession(
        val appCtx: Context?,
        val winCtx: Context?,
        val useAccessibility: Boolean,
        returnActivity: Class<*>?,
        val onPairedAndGranted: Runnable?,
    ) {
        val returnActivity: Class<*>?
        val unit: Float

        var wm: WindowManager? = null
        var root: FrameLayout? = null
        var card: LinearLayout? = null
        var cardBg: GradientDrawable? = null
        var statusDot: View? = null
        var dotBg: GradientDrawable? = null
        var titleTv: TextView? = null
        var statusTv: TextView? = null
        var detailTv: TextView? = null
        var keypadBox: LinearLayout? = null
        var codeDisplayTv: TextView? = null
        val manualCode = StringBuilder()
        var wlp: WindowManager.LayoutParams? = null

        var nsd: NsdManager? = null
        var pairDisc: NsdManager.DiscoveryListener? = null
        var connDisc: NsdManager.DiscoveryListener? = null

        @Volatile var mdnsPairHost: String? = ""
        @Volatile var mdnsPairPort = 0
        @Volatile var mdnsPairFoundAtMs = 0L
        @Volatile var mdnsConnPort = 0
        @Volatile var pairingInFlight = false
        @Volatile var pairedSuccess = false
        @Volatile var keypadShown = false
        @Volatile var tornDown = false
        var lastAttemptedKey: String? = ""

        val pollTask: Runnable =
            object : Runnable {
                public override fun run() {
                    if (tornDown || sOverlaySession != this@OverlaySession) return
                    pollTick()
                    if (!tornDown && !pairedSuccess) {
                        MAIN.postDelayed(this, 350)
                    }
                }
            }

        val safetyTimeout: Runnable = Runnable {
            if (sOverlaySession == this@OverlaySession && !pairedSuccess) {
                dismissPairingOverlay()
            }
        }

        init {
            this.returnActivity =
                if (returnActivity != null) returnActivity else SettingsActivity::class.java
            this.unit = Ui.unit(appCtx)
        }

        private fun dp(v: Float): Int {
            return Math.max(1, Math.round(v * unit))
        }

        fun attach(): Boolean {
            wm = winCtx!!.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
            if (wm == null) return false

            root =
                object : FrameLayout(winCtx) {
                    public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                        if (
                            (keypadShown &&
                                ev != null &&
                                ((ev.getKeyCode() == KeyEvent.KEYCODE_BACK ||
                                    ev.getKeyCode() == KeyEvent.KEYCODE_ESCAPE)))
                        ) {
                            if (ev.getAction() == KeyEvent.ACTION_UP) {
                                collapseKeypad()
                            }
                            return true
                        }
                        return super.dispatchKeyEvent(ev)
                    }
                }

            card = LinearLayout(winCtx)
            card!!.setOrientation(LinearLayout.VERTICAL)
            card!!.setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            cardBg = GradientDrawable()
            cardBg!!.setCornerRadius(dp(16f).toFloat())
            cardBg!!.setColor(-0x14ebe7dc)
            cardBg!!.setStroke(Math.max(2, dp(1.5f)), -0x33c47d0a)
            card!!.setBackground(cardBg)

            // Header row: status dot + title + close X
            val hdr = LinearLayout(winCtx)
            hdr.setOrientation(LinearLayout.HORIZONTAL)
            hdr.setGravity(Gravity.CENTER_VERTICAL)

            statusDot = View(winCtx)
            dotBg = GradientDrawable()
            dotBg!!.setShape(GradientDrawable.OVAL)
            dotBg!!.setColor(-0xc47d0a)
            statusDot!!.setBackground(dotBg)
            val dlp = LinearLayout.LayoutParams(dp(9f), dp(9f))
            dlp.setMarginEnd(dp(8f))
            hdr.addView(statusDot, dlp)

            titleTv = TextView(winCtx)
            titleTv!!.setText(I18n.resourceString(appCtx, R.string.adb_wifi_autopair_title))
            titleTv!!.setTextColor(Color.WHITE)
            Ui.textSize(titleTv!!, 13.5f)
            titleTv!!.setTypeface(Ui.font(appCtx, "semibold"))
            hdr.addView(
                titleTv,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )

            val closeBtn = TextView(winCtx)
            closeBtn.setText("\u2715")
            closeBtn.setTextColor(-0x47000001)
            Ui.textSize(closeBtn, 12.5f)
            closeBtn.setPadding(dp(8f), dp(2f), dp(4f), dp(2f))
            closeBtn.setOnClickListener({ v -> dismissPairingOverlay() })
            hdr.addView(closeBtn)
            card!!.addView(
                hdr,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )

            statusTv = TextView(winCtx)
            statusTv!!.setTextColor(-0xf0b0b0a)
            Ui.textSize(statusTv!!, 11.5f)
            statusTv!!.setLineSpacing(0f, 1.15f)
            statusTv!!.setText(
                I18n.resourceString(
                    appCtx,
                    if (useAccessibility) R.string.adb_wifi_overlay_instr_a11y
                    else R.string.adb_wifi_overlay_instr_keypad,
                )
            )
            val slp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            slp.topMargin = dp(6f)
            card!!.addView(statusTv, slp)

            detailTv = TextView(winCtx)
            detailTv!!.setTextColor(-0x6c3a03)
            Ui.textSize(detailTv!!, 11f)
            detailTv!!.setTypeface(Ui.font(appCtx, "medium"))
            detailTv!!.setText(I18n.resourceString(appCtx, R.string.adb_wifi_listening))
            val dtlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            dtlp.topMargin = dp(5f)
            card!!.addView(detailTv, dtlp)

            // Compact on-screen D-pad keypad container (hidden until fallback needed)
            keypadBox = buildKeypadBox()
            keypadBox!!.setVisibility(View.GONE)
            val klp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            klp.topMargin = dp(8f)
            card!!.addView(keypadBox, klp)

            root!!.addView(
                card,
                FrameLayout.LayoutParams(dp(340f), ViewGroup.LayoutParams.WRAP_CONTENT),
            )

            val winType: Int
            if (useAccessibility) {
                winType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else if (Build.VERSION.SDK_INT >= 26) {
                winType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                winType = WindowManager.LayoutParams.TYPE_PHONE
            }
            wlp =
                WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    winType,
                    (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN),
                    PixelFormat.TRANSLUCENT,
                )
            wlp!!.gravity = Gravity.TOP or Gravity.END
            wlp!!.x = dp(24f)
            wlp!!.y = dp(22f)

            try {
                I18n.keepLtr(appCtx, root)
                wm!!.addView(root, wlp)
            } catch (t: Throwable) {
                android.util.Log.w("tvOSLauncher", "ADB WiFi overlay attach failed", t)
                return false
            }

            startNsdDiscovery()
            MAIN.postDelayed(pollTask, 350)
            MAIN.postDelayed(safetyTimeout, 4 * 60_000L)
            return true
        }

        private fun buildKeypadBox(): LinearLayout {
            val box = LinearLayout(winCtx)
            box.setOrientation(LinearLayout.VERTICAL)

            codeDisplayTv = TextView(winCtx)
            codeDisplayTv!!.setGravity(Gravity.CENTER)
            codeDisplayTv!!.setTextColor(Color.WHITE)
            Ui.textSize(codeDisplayTv!!, 18f)
            codeDisplayTv!!.setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            codeDisplayTv!!.setLetterSpacing(0.18f)
            codeDisplayTv!!.setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            val cbg = GradientDrawable()
            cbg.setCornerRadius(dp(10f).toFloat())
            cbg.setColor(0x26FFFFFF)
            cbg.setStroke(dp(1f), 0x44FFFFFF)
            codeDisplayTv!!.setBackground(cbg)
            updateManualCodeDisplay()
            val cdlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            cdlp.bottomMargin = dp(8f)
            box.addView(codeDisplayTv, cdlp)

            val rows =
                arrayOf<Array<String?>?>(
                    arrayOf<String?>("1", "2", "3", "4", "5"),
                    arrayOf<String?>("6", "7", "8", "9", "0"),
                    arrayOf<String?>("\u232B", "PAIR", "HIDE"),
                )
            for (r in rows.indices) {
                val row = LinearLayout(winCtx)
                row.setOrientation(LinearLayout.HORIZONTAL)
                val rlp =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                if (r > 0) rlp.topMargin = dp(5f)
                for (k in 0 until rows[r]!!.size) {
                    val token = rows[r]!![k]
                    var label = token
                    if ("PAIR" == token)
                        label = I18n.resourceString(appCtx, R.string.adb_wifi_btn_pair)
                    else if ("HIDE" == token)
                        label = I18n.resourceString(appCtx, R.string.text_close)
                    val btn = makeKeyBtn(label, "PAIR" == token)
                    btn.setOnClickListener({ v -> onKeypadPress(token) })
                    val blp =
                        LinearLayout.LayoutParams(0, dp(32f), if ("PAIR" == token) 1.8f else 1f)
                    if (k > 0) blp.setMarginStart(dp(5f))
                    row.addView(btn, blp)
                }
                box.addView(row, rlp)
            }
            return box
        }

        private fun makeKeyBtn(label: String?, primary: Boolean): TextView {
            val tv = TextView(winCtx)
            tv.setText(label)
            tv.setGravity(Gravity.CENTER)
            tv.setFocusable(true)
            tv.setClickable(true)
            Ui.textSize(tv, 12.5f)
            tv.setTypeface(Ui.font(appCtx, "semibold"))
            val baseColor = if (primary) -0x33da9c15 else 0x26FFFFFF
            tv.setTextColor(Color.WHITE)
            val bg = GradientDrawable()
            bg.setCornerRadius(dp(9f).toFloat())
            bg.setColor(baseColor)
            bg.setStroke(dp(1f), if (primary) -0x9f5a06 else 0x33FFFFFF)
            tv.setBackground(bg)
            tv.setOnFocusChangeListener({ v, has ->
                bg.setColor(if (has) Color.WHITE else baseColor)
                tv.setTextColor(if (has) -0xeeeeec else Color.WHITE)
            })
            return tv
        }

        private fun onKeypadPress(token: String?) {
            if ("HIDE" == token) {
                dismissPairingOverlay()
                return
            }
            if ("\u232B" == token) {
                if (manualCode.length > 0) {
                    manualCode.setLength(manualCode.length - 1)
                    updateManualCodeDisplay()
                }
                return
            }
            if ("PAIR" == token) {
                submitManualKeypad()
                return
            }
            if (manualCode.length < 6) {
                manualCode.append(token)
                updateManualCodeDisplay()
                if (manualCode.length == 6) {
                    submitManualKeypad()
                }
            }
        }

        private fun submitManualKeypad() {
            if (pairingInFlight || pairedSuccess) return
            val code = manualCode.toString().trim({ it <= ' ' })
            if (code.length != 6) {
                setBannerStyle(
                    -0xa61f5,
                    I18n.resourceString(appCtx, R.string.adb_wifi_enter_6_digits),
                    detailTv!!.getText()!!.toString(),
                )
                return
            }
            val port = mdnsPairPort
            val host = if (!mdnsPairHost!!.isEmpty()) mdnsPairHost else LocalAdb.localLanIp()
            if (port <= 0) {
                setBannerStyle(
                    -0xa61f5,
                    I18n.resourceString(appCtx, R.string.adb_wifi_waiting_mdns),
                    detailTv!!.getText()!!.toString(),
                )
                return
            }
            triggerPair(host, port, code)
        }

        private fun updateManualCodeDisplay() {
            if (codeDisplayTv == null) return
            val sb = StringBuilder()
            for (i in 0..5) {
                if (i > 0) sb.append(' ')
                sb.append(if (i < manualCode.length) manualCode.get(i) else '_')
            }
            codeDisplayTv!!.setText(sb.toString())
        }

        private fun expandKeypad(port: Int) {
            if (tornDown || keypadShown || pairedSuccess) return
            keypadShown = true
            keypadBox!!.setVisibility(View.VISIBLE)
            setBannerStyle(
                -0xc47d0a,
                I18n.resourceString(appCtx, R.string.adb_wifi_keypad_prompt),
                I18n.resourceString(appCtx, R.string.adb_wifi_detected_pair_port, port),
            )
            // Anchor bottom-left so Android TV's right-side pairing dialog stays 100% visible!
            wlp!!.flags =
                (WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            wlp!!.gravity = Gravity.BOTTOM or Gravity.START
            wlp!!.x = dp(32f)
            wlp!!.y = dp(34f)
            try {
                wm!!.updateViewLayout(root, wlp)
                keypadBox!!.postDelayed(
                    {
                        if (tornDown || !keypadShown) return@postDelayed
                        if (
                            keypadBox!!.getChildCount() > 1 &&
                                keypadBox!!.getChildAt(1) is LinearLayout
                        ) {
                            val firstRow = keypadBox!!.getChildAt(1) as LinearLayout?
                            if (firstRow!!.getChildCount() > 0)
                                firstRow.getChildAt(0)!!.requestFocus()
                        }
                    },
                    140,
                )
            } catch (ignored: Throwable) {}
        }

        private fun collapseKeypad() {
            if (tornDown || !keypadShown) return
            keypadShown = false
            keypadBox!!.setVisibility(View.GONE)
            wlp!!.flags =
                (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            wlp!!.gravity = Gravity.TOP or Gravity.END
            wlp!!.x = dp(24f)
            wlp!!.y = dp(22f)
            try {
                wm!!.updateViewLayout(root, wlp)
            } catch (ignored: Throwable) {}
        }

        private fun setBannerStyle(accentColor: Int, status: String?, detail: String?) {
            if (tornDown) return
            cardBg!!.setStroke(Math.max(2, dp(1.5f)), (accentColor and 0x00FFFFFF) or -0x34000000)
            dotBg!!.setColor(accentColor)
            if (status != null) statusTv!!.setText(status)
            if (detail != null) {
                detailTv!!.setText(detail)
                detailTv!!.setTextColor(
                    if (accentColor == -0xdd3aa2) -0xb52180
                    else
                        (if (accentColor == -0x10bbbc) -0x35a5b
                        else (if (accentColor == -0xa61f5) -0x21fb9 else -0x6c3a03))
                )
            }
        }

        private fun startNsdDiscovery() {
            try {
                nsd = appCtx!!.getSystemService(Context.NSD_SERVICE) as NsdManager?
                if (nsd == null) return
                pairDisc =
                    object : NsdManager.DiscoveryListener {
                        public override fun onStartDiscoveryFailed(st: String?, err: Int) {}

                        public override fun onStopDiscoveryFailed(st: String?, err: Int) {}

                        public override fun onDiscoveryStarted(st: String?) {}

                        public override fun onDiscoveryStopped(st: String?) {}

                        public override fun onServiceLost(info: NsdServiceInfo?) {
                            mdnsPairPort = 0
                            mdnsPairFoundAtMs = 0L
                        }

                        public override fun onServiceFound(info: NsdServiceInfo?) {
                            try {
                                nsd!!.resolveService(
                                    info,
                                    object : NsdManager.ResolveListener {
                                        public override fun onResolveFailed(
                                            si: NsdServiceInfo?,
                                            err: Int,
                                        ) {}

                                        public override fun onServiceResolved(si: NsdServiceInfo?) {
                                            if (tornDown || si == null || si.getPort() <= 0) return
                                            val p = si.getPort()
                                            val ip =
                                                if (si.getHost() != null)
                                                    si.getHost()!!.getHostAddress()
                                                else ""
                                            mdnsPairPort = p
                                            if (ip != null && !ip.isEmpty()) mdnsPairHost = ip
                                            if (mdnsPairFoundAtMs == 0L)
                                                mdnsPairFoundAtMs = System.currentTimeMillis()
                                            MAIN.post({
                                                if (tornDown || pairedSuccess || pairingInFlight)
                                                    return@post
                                                detailTv!!.setText(
                                                    I18n.resourceString(
                                                        appCtx,
                                                        R.string.adb_wifi_pair_service_found,
                                                        p,
                                                    )
                                                )
                                                detailTv!!.setTextColor(-0xb52180)
                                                pollTick()
                                            })
                                        }
                                    },
                                )
                            } catch (ignored: Throwable) {}
                        }
                    }
                connDisc =
                    object : NsdManager.DiscoveryListener {
                        public override fun onStartDiscoveryFailed(st: String?, err: Int) {}

                        public override fun onStopDiscoveryFailed(st: String?, err: Int) {}

                        public override fun onDiscoveryStarted(st: String?) {}

                        public override fun onDiscoveryStopped(st: String?) {}

                        public override fun onServiceLost(info: NsdServiceInfo?) {}

                        public override fun onServiceFound(info: NsdServiceInfo?) {
                            try {
                                nsd!!.resolveService(
                                    info,
                                    object : NsdManager.ResolveListener {
                                        public override fun onResolveFailed(
                                            si: NsdServiceInfo?,
                                            err: Int,
                                        ) {}

                                        public override fun onServiceResolved(si: NsdServiceInfo?) {
                                            if (tornDown || si == null || si.getPort() <= 0) return
                                            val p = si.getPort()
                                            val ip =
                                                if (si.getHost() != null)
                                                    si.getHost()!!.getHostAddress()
                                                else "127.0.0.1"
                                            mdnsConnPort = p
                                            saveConnectEndpoint(appCtx, ip, p)
                                            MAIN.post({
                                                if (
                                                    tornDown ||
                                                        pairedSuccess ||
                                                        pairingInFlight ||
                                                        mdnsPairPort > 0
                                                )
                                                    return@post
                                                detailTv!!.setText(
                                                    I18n.resourceString(
                                                        appCtx,
                                                        R.string.adb_wifi_connect_port_found,
                                                        p,
                                                    )
                                                )
                                            })
                                        }
                                    },
                                )
                            } catch (ignored: Throwable) {}
                        }
                    }
                nsd!!.discoverServices(SERVICE_PAIRING, NsdManager.PROTOCOL_DNS_SD, pairDisc)
                nsd!!.discoverServices(SERVICE_CONNECT, NsdManager.PROTOCOL_DNS_SD, connDisc)
            } catch (ignored: Throwable) {}
        }

        private fun pollTick() {
            if (tornDown || pairingInFlight || pairedSuccess) return

            val scan = if (useAccessibility) PowerService.scanWirelessPairingScreen() else null
            if (scan != null && scan.connectPort > 0 && mdnsConnPort <= 0) {
                mdnsConnPort = scan.connectPort
                saveConnectEndpoint(
                    appCtx,
                    if (scan.connectHost!!.isEmpty()) "127.0.0.1" else scan.connectHost,
                    scan.connectPort,
                )
                if (mdnsPairPort <= 0) {
                    detailTv!!.setText(
                        I18n.resourceString(
                            appCtx,
                            R.string.adb_wifi_connect_port_found,
                            scan.connectPort,
                        )
                    )
                }
            }

            val effPort =
                if (mdnsPairPort > 0) mdnsPairPort else (if (scan != null) scan.pairPort else 0)
            val effHost =
                if (!mdnsPairHost!!.isEmpty()) mdnsPairHost
                else
                    (if (scan != null && !scan.pairHost!!.isEmpty()) scan.pairHost
                    else LocalAdb.localLanIp())
            val effCode = if (scan != null) scan.pairCode else ""

            if (effPort > 0 && effCode!!.length == 6) {
                val key = effHost + ":" + effPort + ":" + effCode
                if (key != lastAttemptedKey) {
                    lastAttemptedKey = key
                    triggerPair(effHost, effPort, effCode)
                    return
                }
            }

            // Fallback to interactive on-screen keypad if pairing service is active and
            // Accessibility
            // isn't available (or couldn't read the code off screen within 2.5 seconds).
            if (effPort > 0 && !keypadShown) {
                if (
                    !useAccessibility ||
                        (mdnsPairFoundAtMs > 0 &&
                            System.currentTimeMillis() - mdnsPairFoundAtMs >= 2500L)
                ) {
                    expandKeypad(effPort)
                }
            }
        }

        private fun triggerPair(host: String?, port: Int, code: String?) {
            if (tornDown || pairingInFlight || pairedSuccess) return
            pairingInFlight = true
            collapseKeypad()
            setBannerStyle(
                -0xa61f5,
                I18n.resourceString(appCtx, R.string.adb_wifi_autopairing),
                I18n.resourceString(appCtx, R.string.adb_wifi_port_code_detail, port, code),
            )

            pairAsync(
                appCtx,
                if ((host == null || host.isEmpty())) "127.0.0.1" else host,
                port,
                code,
                { ok, detail ->
                    if (tornDown) return@pairAsync
                    pairingInFlight = false
                    if (ok) {
                        pairedSuccess = true
                        LocalAdb.setAdbMode(appCtx, LocalAdb.ADB_MODE_WIFI)
                        setBannerStyle(
                            -0xdd3aa2,
                            I18n.resourceString(appCtx, R.string.adb_wifi_paired_granting),
                            I18n.resourceString(appCtx, R.string.adb_wifi_paired_success_sub),
                        )
                        Thread(
                                {
                                    // Ensure connect port is discovered before running permission
                                    // grant
                                    if (getSavedConnectPort(appCtx) <= 0) {
                                        val ep = discoverServiceSync(appCtx, SERVICE_CONNECT, 3000)
                                        if (ep != null && ep.port > 0) {
                                            saveConnectEndpoint(appCtx, ep.host, ep.port)
                                        }
                                    }
                                    LocalAdb.grantAllPermissions(
                                        appCtx,
                                        false,
                                        { grantedOk, msg ->
                                            MAIN.post({
                                                if (tornDown) return@post
                                                val cp = getSavedConnectPort(appCtx)
                                                val toSetup =
                                                    returnActivity == SetupActivity::class.java
                                                val statusStr =
                                                    I18n.resourceString(
                                                        appCtx,
                                                        if (grantedOk)
                                                            R.string.adb_wifi_ready_all_granted
                                                        else R.string.adb_wifi_paired_short,
                                                    )
                                                val detailStr: String?
                                                if (cp > 0) {
                                                    detailStr =
                                                        I18n.resourceString(
                                                            appCtx,
                                                            if (toSetup)
                                                                R.string
                                                                    .adb_wifi_connected_returning_setup
                                                            else
                                                                R.string
                                                                    .adb_wifi_connected_returning_settings,
                                                            cp,
                                                        )
                                                } else {
                                                    detailStr =
                                                        I18n.resourceString(
                                                            appCtx,
                                                            if (toSetup)
                                                                R.string.adb_wifi_returning_setup
                                                            else
                                                                R.string.adb_wifi_returning_settings,
                                                        )
                                                }
                                                setBannerStyle(-0xdd3aa2, statusStr, detailStr)
                                                if (onPairedAndGranted != null) {
                                                    try {
                                                        onPairedAndGranted.run()
                                                    } catch (ignored: Throwable) {}
                                                }
                                                MAIN.postDelayed(
                                                    {
                                                        // Start target activity BEFORE tearing down
                                                        // our visible overlay window
                                                        // (using PowerService context when
                                                        // available) so Android 14+ BAL allows
                                                        // bringing Settings -> Advanced / Setup
                                                        // right back to the foreground.
                                                        val starter =
                                                            if (PowerService.instance != null)
                                                                PowerService.instance
                                                            else appCtx
                                                        try {
                                                            val back =
                                                                Intent(starter, returnActivity)
                                                                    .addFlags(
                                                                        (Intent
                                                                            .FLAG_ACTIVITY_NEW_TASK or
                                                                            Intent
                                                                                .FLAG_ACTIVITY_SINGLE_TOP or
                                                                            Intent
                                                                                .FLAG_ACTIVITY_REORDER_TO_FRONT)
                                                                    )
                                                            if (
                                                                returnActivity ==
                                                                    SettingsActivity::class.java
                                                            ) {
                                                                back.putExtra(
                                                                    "page",
                                                                    SettingsActivity.ADVANCED,
                                                                )
                                                                back.putExtra("keep_if_same", true)
                                                            }
                                                            starter!!.startActivity(back)
                                                        } catch (ignored: Throwable) {}

                                                        MAIN.postDelayed(
                                                            Runnable({
                                                                AdbWifi.dismissPairingOverlay()
                                                            }),
                                                            200,
                                                        )
                                                        // Belt-and-suspenders fallback on
                                                        // hyper-strict Android 14+ OEM ROMs:
                                                        // if startActivity was suppressed, bring
                                                        // the screen back via our live ADB WiFi
                                                        // link.
                                                        MAIN.postDelayed(
                                                            {
                                                                val inFg =
                                                                    if (
                                                                        (returnActivity ==
                                                                            SetupActivity::class
                                                                                .java)
                                                                    )
                                                                        SetupActivity.sIsForeground
                                                                    else
                                                                        SettingsActivity
                                                                            .sIsForeground
                                                                if (inFg) return@postDelayed
                                                                val pkg = appCtx!!.getPackageName()
                                                                val cmd =
                                                                    if (
                                                                        (returnActivity ==
                                                                            SetupActivity::class
                                                                                .java)
                                                                    )
                                                                        ("am start -f 0x30020000 -n " +
                                                                            pkg +
                                                                            "/.SetupActivity")
                                                                    else
                                                                        (("am start -f 0x30020000 -n " +
                                                                            pkg +
                                                                            "/.SettingsActivity --es page advanced --ez keep_if_same true"))
                                                                Thread(
                                                                        {
                                                                            try {
                                                                                LocalAdb
                                                                                    .execShellOutput(
                                                                                        appCtx,
                                                                                        cmd,
                                                                                    )
                                                                            } catch (
                                                                                ignored:
                                                                                    Throwable) {}
                                                                        },
                                                                        "adb-wifi-return",
                                                                    )
                                                                    .start()
                                                            },
                                                            750,
                                                        )
                                                    },
                                                    2000,
                                                )
                                            })
                                        },
                                    )
                                },
                                "adb-wifi-post-pair",
                            )
                            .start()
                    } else {
                        setBannerStyle(
                            -0x10bbbc,
                            I18n.resourceString(appCtx, R.string.adb_wifi_pair_failed_banner),
                            if (detail != null) detail else "TLS/SPAKE2 error",
                        )
                        manualCode.setLength(0)
                        updateManualCodeDisplay()
                    }
                },
            )
        }

        fun teardown() {
            if (tornDown) return
            tornDown = true
            MAIN.removeCallbacks(pollTask)
            MAIN.removeCallbacks(safetyTimeout)
            if (nsd != null) {
                try {
                    if (pairDisc != null) nsd!!.stopServiceDiscovery(pairDisc)
                } catch (ignored: Throwable) {}

                try {
                    if (connDisc != null) nsd!!.stopServiceDiscovery(connDisc)
                } catch (ignored: Throwable) {}
            }
            if (wm != null && root != null) {
                try {
                    wm!!.removeViewImmediate(root)
                } catch (ignored: Throwable) {}
            }
            root = null
            wm = null
        }
    }

    // =========================================================================
    // INTERACTIVE ADB WIFI PAIRING UI + CHROMECAST / ANDROID 14 INSTRUCTIONS
    // =========================================================================

    fun showPairingDialog(activity: Activity?, onPairedAndGranted: Runnable?) {
        if (activity == null || activity.isFinishing()) return
        if (isPairingOverlayActive) {
            dismissPairingOverlay()
        }
        val c = activity
        val dp12 = Math.max(1, Math.round(12 * Ui.unit(c)))
        val dp8 = Math.max(1, Math.round(8 * Ui.unit(c)))

        val scroll = ScrollView(c)
        val root = LinearLayout(c)
        root.setOrientation(LinearLayout.VERTICAL)
        root.setPadding(dp12, dp8, dp12, dp8)

        // Live NSD discovery & overlay readiness banner
        val scanTv = TextView(c)
        scanTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        scanTv.setTypeface(Typeface.DEFAULT_BOLD)
        scanTv.setTextColor(if (canShowPairingOverlay(c)) -0xb52180 else -0x6c3a03)
        scanTv.setPadding(dp12, dp8, dp12, dp8)
        val scanBg = GradientDrawable()
        scanBg.setCornerRadius(dp8.toFloat())
        scanBg.setColor(if (canShowPairingOverlay(c)) 0x2222C55E else 0x223B82F6)
        scanTv.setBackground(scanBg)
        scanTv.setText(
            if (!isSupported)
                I18n.resourceString(
                    c,
                    R.string.adb_wifi_requires_android_11_detail,
                    Build.VERSION.RELEASE,
                )
            else
                (if (PowerService.instance != null)
                    I18n.resourceString(c, R.string.adb_wifi_banner_handsfree_ready)
                else
                    (if (canShowPairingOverlay(c))
                        I18n.resourceString(c, R.string.adb_wifi_banner_overlay_ready)
                    else I18n.resourceString(c, R.string.adb_wifi_banner_click_start)))
        )
        root.addView(
            scanTv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Step-by-step instructions specifically helping Chromecast with Google TV (Android 14)
        // users
        val instrTv = TextView(c)
        instrTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        instrTv.setTextColor(-0x220b0b0a)
        instrTv.setLineSpacing(0f, 1.14f)
        instrTv.setText(I18n.resourceString(c, R.string.adb_wifi_instructions))
        val ilp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        ilp.topMargin = Math.max(1, Math.round(6 * Ui.unit(c)))
        ilp.bottomMargin = Math.max(1, Math.round(6 * Ui.unit(c)))
        root.addView(instrTv, ilp)

        // Compact 2x2 optional manual inputs (also auto-populated if pairing service is already
        // active)
        val row1 = LinearLayout(c)
        row1.setOrientation(LinearLayout.HORIZONTAL)
        val hostEt = EditText(c)
        hostEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        hostEt.setHint(I18n.resourceString(c, R.string.adb_wifi_hint_ip))
        val defIp = LocalAdb.localLanIp()
        hostEt.setText(if (defIp != null && !defIp.isEmpty()) defIp else getSavedWifiHost(c))
        hostEt.setSingleLine(true)
        val r1a = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        r1a.setMarginEnd(dp8)
        row1.addView(hostEt, r1a)

        val portEt = EditText(c)
        portEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        portEt.setHint(I18n.resourceString(c, R.string.adb_wifi_hint_pair_port))
        portEt.setInputType(InputType.TYPE_CLASS_NUMBER)
        portEt.setSingleLine(true)
        row1.addView(portEt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(
            row1,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val row2 = LinearLayout(c)
        row2.setOrientation(LinearLayout.HORIZONTAL)
        val codeEt = EditText(c)
        codeEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        codeEt.setHint(I18n.resourceString(c, R.string.adb_wifi_hint_code))
        codeEt.setInputType(InputType.TYPE_CLASS_NUMBER)
        codeEt.setSingleLine(true)
        val r2a = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        r2a.setMarginEnd(dp8)
        row2.addView(codeEt, r2a)

        val connectPortEt = EditText(c)
        connectPortEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        connectPortEt.setHint(I18n.resourceString(c, R.string.adb_wifi_hint_connect_port))
        val savedConn = getSavedConnectPort(c)
        if (savedConn > 0) connectPortEt.setText((savedConn).toString())
        connectPortEt.setInputType(InputType.TYPE_CLASS_NUMBER)
        connectPortEt.setSingleLine(true)
        row2.addView(
            connectPortEt,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        root.addView(
            row2,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        scroll.addView(root)

        // Background NSD live discovery for pairing & connect ports while dialog is open
        val nsdRef = arrayOf<NsdManager?>(null)
        val pairDisc = arrayOf<NsdManager.DiscoveryListener?>(null)
        val connDisc = arrayOf<NsdManager.DiscoveryListener?>(null)
        if (isSupported) {
            try {
                val nsd =
                    c.getApplicationContext()!!.getSystemService(Context.NSD_SERVICE) as NsdManager?
                nsdRef[0] = nsd
                if (nsd != null) {
                    pairDisc[0] =
                        object : NsdManager.DiscoveryListener {
                            public override fun onStartDiscoveryFailed(st: String?, err: Int) {}

                            public override fun onStopDiscoveryFailed(st: String?, err: Int) {}

                            public override fun onDiscoveryStarted(st: String?) {}

                            public override fun onDiscoveryStopped(st: String?) {}

                            public override fun onServiceLost(info: NsdServiceInfo?) {}

                            public override fun onServiceFound(info: NsdServiceInfo?) {
                                try {
                                    nsd.resolveService(
                                        info,
                                        object : NsdManager.ResolveListener {
                                            public override fun onResolveFailed(
                                                si: NsdServiceInfo?,
                                                err: Int,
                                            ) {}

                                            public override fun onServiceResolved(
                                                si: NsdServiceInfo?
                                            ) {
                                                if (si == null || si.getPort() <= 0) return
                                                val p = si.getPort()
                                                val ip =
                                                    if (si.getHost() != null)
                                                        si.getHost()!!.getHostAddress()
                                                    else ""
                                                MAIN.post({
                                                    if (activity.isFinishing()) return@post
                                                    if (
                                                        portEt
                                                            .getText()!!
                                                            .toString()
                                                            .trim({ it <= ' ' })
                                                            .isEmpty()
                                                    ) {
                                                        portEt.setText((p).toString())
                                                    }
                                                    if (
                                                        ip != null &&
                                                            !ip.isEmpty() &&
                                                            hostEt
                                                                .getText()!!
                                                                .toString()
                                                                .trim({ it <= ' ' })
                                                                .isEmpty()
                                                    ) {
                                                        hostEt.setText(ip)
                                                    }
                                                    scanTv.setTextColor(-0xb52180)
                                                    scanTv.setText(
                                                        (I18n.resourceString(
                                                            c,
                                                            R.string.adb_wifi_detected_pair_port,
                                                            p,
                                                        ) +
                                                            (if (ip != null && !ip.isEmpty())
                                                                " (" + ip + ")"
                                                            else ""))
                                                    )
                                                })
                                            }
                                        },
                                    )
                                } catch (ignored: Throwable) {}
                            }
                        }
                    connDisc[0] =
                        object : NsdManager.DiscoveryListener {
                            public override fun onStartDiscoveryFailed(st: String?, err: Int) {}

                            public override fun onStopDiscoveryFailed(st: String?, err: Int) {}

                            public override fun onDiscoveryStarted(st: String?) {}

                            public override fun onDiscoveryStopped(st: String?) {}

                            public override fun onServiceLost(info: NsdServiceInfo?) {}

                            public override fun onServiceFound(info: NsdServiceInfo?) {
                                try {
                                    nsd.resolveService(
                                        info,
                                        object : NsdManager.ResolveListener {
                                            public override fun onResolveFailed(
                                                si: NsdServiceInfo?,
                                                err: Int,
                                            ) {}

                                            public override fun onServiceResolved(
                                                si: NsdServiceInfo?
                                            ) {
                                                if (si == null || si.getPort() <= 0) return
                                                val p = si.getPort()
                                                val ip =
                                                    if (si.getHost() != null)
                                                        si.getHost()!!.getHostAddress()
                                                    else "127.0.0.1"
                                                saveConnectEndpoint(c, ip, p)
                                                MAIN.post({
                                                    if (activity.isFinishing()) return@post
                                                    if (
                                                        connectPortEt
                                                            .getText()!!
                                                            .toString()
                                                            .trim({ it <= ' ' })
                                                            .isEmpty()
                                                    ) {
                                                        connectPortEt.setText((p).toString())
                                                    }
                                                })
                                            }
                                        },
                                    )
                                } catch (ignored: Throwable) {}
                            }
                        }
                    nsd.discoverServices(SERVICE_PAIRING, NsdManager.PROTOCOL_DNS_SD, pairDisc[0])
                    nsd.discoverServices(SERVICE_CONNECT, NsdManager.PROTOCOL_DNS_SD, connDisc[0])
                }
            } catch (ignored: Throwable) {}
        }

        val stopScans = Runnable {
            if (nsdRef[0] != null) {
                try {
                    if (pairDisc[0] != null) nsdRef[0]!!.stopServiceDiscovery(pairDisc[0])
                } catch (ignored: Throwable) {}

                try {
                    if (connDisc[0] != null) nsdRef[0]!!.stopServiceDiscovery(connDisc[0])
                } catch (ignored: Throwable) {}
            }
        }

        val dlg =
            AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(I18n.resourceString(c, R.string.adb_wifi_dialog_title))!!
                .setView(scroll)!!
                .setPositiveButton(
                    I18n.resourceString(c, R.string.adb_wifi_btn_start_overlay),
                    { d, w ->
                        stopScans.run()
                        if (!isSupported) {
                            android.widget.Toast.makeText(
                                    activity,
                                    I18n.resourceString(c, R.string.adb_wifi_requires_android_11),
                                    android.widget.Toast.LENGTH_LONG,
                                )!!
                                .show()
                            return@setPositiveButton
                        }
                        if (canShowPairingOverlay(c)) {
                            if (!startPairingOverlay(activity, onPairedAndGranted, true)) {
                                android.widget.Toast.makeText(
                                        activity,
                                        I18n.resourceString(c, R.string.adb_wifi_overlay_failed),
                                        android.widget.Toast.LENGTH_LONG,
                                    )!!
                                    .show()
                            }
                        } else {
                            showOverlayPermissionPrompt(activity, onPairedAndGranted)
                        }
                    },
                )!!
                .setNeutralButton(
                    I18n.resourceString(
                        c,
                        if (isWifiPaired(c)) R.string.adb_wifi_btn_grant_manual
                        else R.string.adb_wifi_btn_pair_manual,
                    ),
                    { d, w ->
                        stopScans.run()
                        val h = hostEt.getText()!!.toString().trim({ it <= ' ' })
                        val pStr = portEt.getText()!!.toString().trim({ it <= ' ' })
                        val code = codeEt.getText()!!.toString().trim({ it <= ' ' })
                        val cpStr = connectPortEt.getText()!!.toString().trim({ it <= ' ' })
                        if (!cpStr.isEmpty()) {
                            try {
                                val cp = Integer.parseInt(cpStr)
                                if (cp > 0 && cp <= 65535)
                                    saveConnectEndpoint(c, if (h.isEmpty()) "127.0.0.1" else h, cp)
                            } catch (ignored: Throwable) {}
                        }
                        LocalAdb.setAdbMode(c, LocalAdb.ADB_MODE_WIFI)
                        if (pStr.isEmpty() || code.isEmpty()) {
                            if (isWifiPaired(c)) {
                                runWifiGrantWithProgress(activity, onPairedAndGranted)
                            } else {
                                android.widget.Toast.makeText(
                                        activity,
                                        I18n.resourceString(
                                            c,
                                            R.string.adb_wifi_enter_port_and_code,
                                        ),
                                        android.widget.Toast.LENGTH_LONG,
                                    )!!
                                    .show()
                            }
                            return@setNeutralButton
                        }
                        val pairPort: Int
                        try {
                            pairPort = Integer.parseInt(pStr)
                        } catch (nfe: NumberFormatException) {
                            android.widget.Toast.makeText(
                                    activity,
                                    I18n.resourceString(c, R.string.adb_wifi_invalid_pair_port),
                                    android.widget.Toast.LENGTH_LONG,
                                )!!
                                .show()
                            return@setNeutralButton
                        }

                        val prog =
                            AlertDialog.Builder(
                                    activity,
                                    android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                )
                                .setTitle(
                                    I18n.resourceString(c, R.string.adb_wifi_pairing_progress_title)
                                )!!
                                .setMessage(
                                    I18n.resourceString(c, R.string.adb_wifi_pairing_progress_msg)
                                )!!
                                .setCancelable(false)!!
                                .create()
                        prog!!.show()
                        pairAsync(
                            c,
                            if (h.isEmpty()) "127.0.0.1" else h,
                            pairPort,
                            code,
                            { ok, detail ->
                                if (activity.isFinishing()) return@pairAsync
                                try {
                                    prog.dismiss()
                                } catch (ignored: Throwable) {}

                                if (ok) {
                                    runWifiGrantWithProgress(activity, onPairedAndGranted)
                                } else {
                                    AlertDialog.Builder(
                                            activity,
                                            android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                        )
                                        .setTitle(
                                            I18n.resourceString(
                                                c,
                                                R.string.adb_wifi_pair_failed_title,
                                            )
                                        )!!
                                        .setMessage(
                                            I18n.resourceString(
                                                c,
                                                R.string.adb_wifi_pair_failed_msg,
                                                detail,
                                            )
                                        )!!
                                        .setPositiveButton(
                                            I18n.resourceString(c, R.string.adb_wifi_btn_try_again),
                                            { d2, w2 ->
                                                showPairingDialog(activity, onPairedAndGranted)
                                            },
                                        )!!
                                        .setNegativeButton(
                                            I18n.resourceString(c, R.string.text_close),
                                            null,
                                        )!!
                                        .show()
                                }
                            },
                        )
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(c, R.string.text_cancel),
                    { d, w -> stopScans.run() },
                )!!
                .create()
        dlg!!.setOnDismissListener({ dialog -> stopScans.run() })
        dlg.show()
        Ui.setupDialogEditText(portEt, dlg)
        Ui.setupDialogEditText(codeEt, dlg)
        Ui.setupDialogEditText(hostEt, dlg)
        Ui.setupDialogEditText(connectPortEt, dlg)
    }

    private fun showOverlayPermissionPrompt(activity: Activity?, onPairedAndGranted: Runnable?) {
        val c = activity
        AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(I18n.resourceString(c, R.string.adb_wifi_overlay_perm_title))!!
            .setMessage(I18n.resourceString(c, R.string.adb_wifi_overlay_perm_msg))!!
            .setPositiveButton(
                I18n.resourceString(c, R.string.adb_wifi_btn_open_a11y),
                { d, w ->
                    Suggestions.start(activity!!, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
            )!!
            .setNeutralButton(
                I18n.resourceString(c, R.string.adb_wifi_btn_display_over_apps),
                { d, w ->
                    val ov =
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + activity!!.getPackageName()!!),
                        )
                    if (!Suggestions.start(activity, ov)) {
                        Suggestions.start(
                            activity,
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
                        )
                    }
                },
            )!!
            .setNegativeButton(I18n.resourceString(c, R.string.text_cancel), null)!!
            .show()
    }

    private fun runWifiGrantWithProgress(activity: Activity?, onDone: Runnable?) {
        val c = activity
        val prog =
            AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(I18n.resourceString(c, R.string.adb_wifi_connected_title))!!
                .setMessage(I18n.resourceString(c, R.string.adb_wifi_connected_granting_msg))!!
                .setCancelable(false)!!
                .create()
        prog!!.show()
        LocalAdb.grantAllPermissions(
            c,
            false,
            { ok, msg ->
                MAIN.post({
                    if (activity!!.isFinishing()) return@post
                    try {
                        prog.dismiss()
                    } catch (ignored: Throwable) {}

                    if (ok) {
                        android.widget.Toast.makeText(
                                activity,
                                I18n.resourceString(c, R.string.adb_wifi_toast_paired_granted),
                                android.widget.Toast.LENGTH_LONG,
                            )!!
                            .show()
                    } else {
                        android.widget.Toast.makeText(
                                activity,
                                I18n.resourceString(c, R.string.adb_wifi_toast_paired_keep_on),
                                android.widget.Toast.LENGTH_LONG,
                            )!!
                            .show()
                    }
                    if (onDone != null) onDone.run()
                })
            },
        )
    }
}
