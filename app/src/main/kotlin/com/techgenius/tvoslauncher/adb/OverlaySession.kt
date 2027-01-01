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
import com.techgenius.tvoslauncher.settings.row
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

internal class OverlaySession(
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
                if (tornDown || AdbWifi.sOverlaySession != this@OverlaySession) return
                pollTick()
                if (!tornDown && !pairedSuccess) {
                    AdbWifi.MAIN.postDelayed(this, 350)
                }
            }
        }

    val safetyTimeout: Runnable = Runnable {
        if (AdbWifi.sOverlaySession == this@OverlaySession && !pairedSuccess) {
            AdbWifi.dismissPairingOverlay()
        }
    }

    init {
        this.returnActivity =
            if (returnActivity != null) returnActivity else SettingsActivity::class.java
        this.unit = Ui.unit(appCtx)
    }

    internal fun dp(v: Float): Int {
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
        closeBtn.setOnClickListener({ v -> AdbWifi.dismissPairingOverlay() })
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
        AdbWifi.MAIN.postDelayed(pollTask, 350)
        AdbWifi.MAIN.postDelayed(safetyTimeout, 4 * 60_000L)
        return true
    }

    internal fun buildKeypadBox(): LinearLayout {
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

    internal fun makeKeyBtn(label: String?, primary: Boolean): TextView {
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

    internal fun onKeypadPress(token: String?) {
        if ("HIDE" == token) {
            AdbWifi.dismissPairingOverlay()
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

    internal fun submitManualKeypad() {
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

    internal fun updateManualCodeDisplay() {
        if (codeDisplayTv == null) return
        val sb = StringBuilder()
        for (i in 0..5) {
            if (i > 0) sb.append(' ')
            sb.append(if (i < manualCode.length) manualCode.get(i) else '_')
        }
        codeDisplayTv!!.setText(sb.toString())
    }

    internal fun expandKeypad(port: Int) {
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

    internal fun collapseKeypad() {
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

    internal fun setBannerStyle(accentColor: Int, status: String?, detail: String?) {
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

    internal fun startNsdDiscovery() {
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
                                        AdbWifi.MAIN.post({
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
                                        AdbWifi.saveConnectEndpoint(appCtx, ip, p)
                                        AdbWifi.MAIN.post({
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
            nsd!!.discoverServices(AdbWifi.SERVICE_PAIRING, NsdManager.PROTOCOL_DNS_SD, pairDisc)
            nsd!!.discoverServices(AdbWifi.SERVICE_CONNECT, NsdManager.PROTOCOL_DNS_SD, connDisc)
        } catch (ignored: Throwable) {}
    }

    internal fun pollTick() {
        if (tornDown || pairingInFlight || pairedSuccess) return

        val scan = if (useAccessibility) PowerService.scanWirelessPairingScreen() else null
        if (scan != null && scan.connectPort > 0 && mdnsConnPort <= 0) {
            mdnsConnPort = scan.connectPort
            AdbWifi.saveConnectEndpoint(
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

    internal fun triggerPair(host: String?, port: Int, code: String?) {
        if (tornDown || pairingInFlight || pairedSuccess) return
        pairingInFlight = true
        collapseKeypad()
        setBannerStyle(
            -0xa61f5,
            I18n.resourceString(appCtx, R.string.adb_wifi_autopairing),
            I18n.resourceString(appCtx, R.string.adb_wifi_port_code_detail, port, code),
        )

        AdbWifi.pairAsync(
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
                                if (AdbWifi.getSavedConnectPort(appCtx) <= 0) {
                                    val ep = AdbWifi.discoverServiceSync(appCtx, AdbWifi.SERVICE_CONNECT, 3000)
                                    if (ep != null && ep.port > 0) {
                                        AdbWifi.saveConnectEndpoint(appCtx, ep.host, ep.port)
                                    }
                                }
                                LocalAdb.grantAllPermissions(
                                    appCtx,
                                    false,
                                    { grantedOk, msg ->
                                        AdbWifi.MAIN.post({
                                            if (tornDown) return@post
                                            val cp = AdbWifi.getSavedConnectPort(appCtx)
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
                                            AdbWifi.MAIN.postDelayed(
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

                                                    AdbWifi.MAIN.postDelayed(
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
                                                    AdbWifi.MAIN.postDelayed(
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
        AdbWifi.MAIN.removeCallbacks(pollTask)
        AdbWifi.MAIN.removeCallbacks(safetyTimeout)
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
