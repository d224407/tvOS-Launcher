package com.techgenius.tvoslauncher.adb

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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.ui.I18n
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

internal fun AdbWifi.prefs(c: Context): SharedPreferences? {
    return c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}

internal fun AdbWifi.getSavedWifiHost(c: Context?): String {
    if (c == null) return "127.0.0.1"
    val h = prefs(c)!!.getString(KEY_WIFI_HOST, "")!!.trim({ it <= ' ' })
    return if (h.isEmpty()) "127.0.0.1" else h
}

internal fun AdbWifi.isWirelessDebuggingSettingEnabled(c: Context?): Boolean {
    if (c == null) return false
    try {
        return Settings.Global.getInt(c.getContentResolver(), "adb_wifi_enabled", 0) == 1
    } catch (ignored: Throwable) {
        return false
    }
}

internal fun AdbWifi.isTcpOpen(host: String?, port: Int, timeoutMs: Int): Boolean {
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

internal fun AdbWifi.derTag(tag: Int, content: ByteArray): ByteArray {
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
internal fun AdbWifi.derSeq(vararg parts: ByteArray?): ByteArray {
    val b = ByteArrayOutputStream()
    for (p in parts) b.write(p)
    return derTag(0x30, b.toByteArray())
}

internal fun AdbWifi.derOid(oidBytes: ByteArray?): ByteArray {
    return derTag(0x06, oidBytes!!)
}

internal fun AdbWifi.derInt(v: BigInteger): ByteArray {
    return derTag(0x02, v.toByteArray()!!)
}

internal fun AdbWifi.derBitString(bytes: ByteArray): ByteArray {
    val content = ByteArray(bytes.size + 1)
    content[0] = 0 // 0 unused bits
    System.arraycopy(bytes, 0, content, 1, bytes.size)
    return derTag(0x03, content)
}

/** Upgrades an open plain TCP socket to TLS 1.3 after the ADB A_STLS handshake. */
@Throws(Exception::class)
internal fun AdbWifi.upgradeSocketToTls(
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

internal fun AdbWifi.makeNonce12(seq: Long): ByteArray {
    val nonce = ByteArray(12)
    ByteBuffer.wrap(nonce).order(ByteOrder.LITTLE_ENDIAN!!).putLong(0, seq)
    return nonce
}

internal fun AdbWifi.openDeveloperOptions(c: Context?) {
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

@Throws(Exception::class)
internal fun AdbWifi.buildTbsCertificate(kp: KeyPair?): ByteArray {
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

@Throws(Exception::class)
internal fun AdbWifi.buildAdbSslContext(kp: KeyPair?): SSLContext {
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

internal fun AdbWifi.runWifiGrantWithProgress(activity: Activity?, onDone: Runnable?) {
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

@Throws(Exception::class)
internal fun AdbWifi.hkdfSha256Aes128Key(ikm: ByteArray?): ByteArray {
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

internal fun AdbWifi.showOverlayPermissionPrompt(activity: Activity?, onPairedAndGranted: Runnable?) {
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
