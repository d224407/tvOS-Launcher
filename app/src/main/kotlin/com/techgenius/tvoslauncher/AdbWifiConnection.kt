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
import com.techgenius.tvoslauncher.AdbWifi.Api31SslHelper
import com.techgenius.tvoslauncher.AdbWifi.Endpoint

internal fun AdbWifi.getSavedConnectPort(c: Context?): Int {
    if (c == null) return -1
    return prefs(c)!!.getInt(KEY_WIFI_CONNECT_PORT, -1)
}

internal fun AdbWifi.saveConnectEndpoint(c: Context?, host: String?, port: Int) {
    if (c == null) return
    val ed = prefs(c)!!.edit()
    if (host != null && !host.trim({ it <= ' ' }).isEmpty())
        ed!!.putString(KEY_WIFI_HOST, host.trim({ it <= ' ' }))
    if (port > 0 && port <= 65535) ed!!.putInt(KEY_WIFI_CONNECT_PORT, port)
    ed!!.apply()
}

// =========================================================================
// NSD (mDNS) DISCOVERY FOR WIRELESS DEBUGGING CONNECT & PAIRING PORTS
// =========================================================================

internal fun AdbWifi.discoverServiceSync(c: Context?, serviceType: String?, timeoutMs: Int): Endpoint? {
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
internal fun AdbWifi.resolveConnectEndpoint(c: Context?, probeTimeoutMs: Int): Endpoint? {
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

/**
 * Exports 64-byte RFC 5705 TLS keying material with label "adb-label\0" (API 31+ SDK / API 30
 * Conscrypt).
 */
@Throws(Exception::class)
internal fun AdbWifi.exportAdbKeyingMaterial(sock: SSLSocket?): ByteArray {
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
