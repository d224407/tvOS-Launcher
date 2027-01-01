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
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.adb.AdbWifi.PairCallback
import com.techgenius.tvoslauncher.settings.dialog
import com.techgenius.tvoslauncher.settings.version
import com.techgenius.tvoslauncher.setup.show
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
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

internal fun AdbWifi.isWifiPaired(c: Context?): Boolean {
    return c != null && prefs(c)!!.getBoolean(KEY_WIFI_PAIRED, false)
}

internal fun AdbWifi.setWifiPaired(c: Context?, paired: Boolean) {
    if (c == null) return
    prefs(c)!!.edit()!!.putBoolean(KEY_WIFI_PAIRED, paired)!!.apply()
}

// WIRELESS DEBUGGING PAIRING (adb pair host:port code)

internal fun AdbWifi.pairAsync(c: Context?, host: String?, port: Int, pairingCode: String?, cb: PairCallback?) {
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
internal fun AdbWifi.pairBlocking(c: Context?, host: String?, port: Int, pairingCode: String?): String {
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
internal fun AdbWifi.writePairingPacket(out: OutputStream, type: Byte, payload: ByteArray) {
    val buf = ByteBuffer.allocate(6 + payload.size).order(ByteOrder.BIG_ENDIAN!!)
    buf.put(PKT_VERSION)
    buf.put(type)
    buf.putInt(payload.size)
    buf.put(payload)
    out.write(buf.array())
    out.flush()
}

@Throws(Exception::class)
internal fun AdbWifi.readPairingPacket(`in`: DataInputStream, expectedType: Byte): ByteArray {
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

internal fun AdbWifi.canShowPairingOverlay(c: Context?): Boolean {
    if (PowerService.instance != null) return true
    if (c == null) return false
    return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c)
}

internal fun AdbWifi.dismissPairingOverlay() {
    val s = sOverlaySession
    sOverlaySession = null
    sOverlayStartedAtMs = 0L
    if (s != null) {
        MAIN.post(Runnable({ s.teardown() }))
    }
}

internal fun AdbWifi.dismissPairingOverlayIfReturned() {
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
internal fun AdbWifi.startPairingOverlay(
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

// INTERACTIVE ADB WIFI PAIRING UI + CHROMECAST / ANDROID 14 INSTRUCTIONS

internal fun AdbWifi.showPairingDialog(activity: Activity?, onPairedAndGranted: Runnable?) {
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
