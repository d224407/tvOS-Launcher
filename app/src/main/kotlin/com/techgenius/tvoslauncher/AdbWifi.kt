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

    internal val PREF = "adb_state"
    internal val KEY_WIFI_PAIRED = "wifi_paired"
    internal val KEY_WIFI_HOST = "wifi_host"
    internal val KEY_WIFI_CONNECT_PORT = "wifi_connect_port"
    internal val KEY_WIFI_GUID = "wifi_guid"

    internal val PEER_INFO_SIZE = 8192
    internal val PEER_TYPE_RSA_PUB_KEY: Byte = 0
    internal val PEER_TYPE_DEVICE_GUID: Byte = 1
    internal val PKT_VERSION: Byte = 1
    internal val PKT_TYPE_SPAKE2: Byte = 0
    internal val PKT_TYPE_PEER_INFO: Byte = 1
    internal val TLS_EXPORT_LABEL = "adb-label\u0000"
    internal val TLS_EXPORT_LEN = 64

    internal val MAIN = Handler(Looper.getMainLooper())
    @Volatile internal var cachedCert: X509Certificate? = null

    val isSupported: Boolean
        get() {
            return Build.VERSION.SDK_INT >= 30
        }

    // =========================================================================
    // ALWAYS-ON-TOP ADB WIFI AUTO-PAIR OVERLAY (mDNS PORT + SCREEN CODE READER)
    // =========================================================================

    @Volatile internal var sOverlaySession: OverlaySession? = null
    @Volatile internal var sOverlayStartedAtMs = 0L

    val isPairingOverlayActive: Boolean
        get() {
            return sOverlaySession != null
        }

    fun interface PairCallback {
        fun onResult(success: Boolean, detail: String?)
    }

    class Endpoint(val host: String?, val port: Int)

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

    internal object Api31SslHelper {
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

}
