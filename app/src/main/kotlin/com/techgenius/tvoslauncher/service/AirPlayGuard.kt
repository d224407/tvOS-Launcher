package com.techgenius.tvoslauncher.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.present.BootReceiver
import java.net.InetAddress
import org.json.JSONObject

/**
 * Keeps the AirPlay receiver (io.github.jqssun.airplay) visible to Macs and iPhones. Only acts when
 * that app is installed. After long sleeps it can keep running without announcing itself; tvOS
 * Launcher then asks the network the way a Mac does (an mDNS query) and, if the receiver doesn't
 * answer, re-applies its server name through the app's settings receiver, which restarts the server
 * and re-announces it in the background. If the app was fully stopped, it is started through its
 * own start-up receiver, also with nothing on screen. Checked on wake, when the network returns and
 * every 15 minutes while Home is open.
 */
object AirPlayGuard {
    val PKG = "io.github.jqssun.airplay"
    val RECEIVER: String? = PKG + ".SettingsReceiver"
    private var lastCheck: Long = 0
    private var busy: Boolean = false

    fun check(ctx: Context, force: Boolean) {
        val c = ctx.getApplicationContext()
        val now = System.currentTimeMillis()
        if (
            busy ||
                !Suggestions.installed(c!!, PKG) ||
                (!force && now - lastCheck < 10 * 60 * 1000L)
        )
            return
        lastCheck = now
        busy = true
        learnName(c)
        val h = Handler(Looper.getMainLooper())
        // After waking, give Wi-Fi a moment before asking the network.
        h.postDelayed(
            {
                Thread({
                        val visible = visibleOnNetwork(c)
                        h.post({
                            busy = false
                            if (visible) return@post
                            android.util.Log.i(
                                "TvHome",
                                "AirPlay not answering on the network; restarting it",
                            )
                            restart(c)
                            h.postDelayed(
                                {
                                    Thread({
                                            if (!visibleOnNetwork(c)) h.post({ launchBriefly(c) })
                                            lastCheck = System.currentTimeMillis()
                                        })
                                        .start()
                                },
                                8000,
                            )
                        })
                    })
                    .start()
            },
            (if (force) 8000 else 0).toLong(),
        )
    }

    /**
     * Sends an mDNS query for AirPlay receivers (224.0.0.251:5353) and listens for 3 s for an
     * answer carrying this receiver's name. Returns true when unsure, so it never restarts on a
     * guess.
     */
    fun visibleOnNetwork(c: Context): Boolean {
        val name = c.getSharedPreferences("airplay", Context.MODE_PRIVATE)!!.getString("name", null)
        if (name == null) return true
        val wm = c.getSystemService(WifiManager::class.java)
        val lock = wm!!.createMulticastLock("tvos_airplay_check")
        var sock: java.net.DatagramSocket? = null
        try {
            lock!!.acquire()
            val group = InetAddress.getByName("224.0.0.251")
            // Query from an ordinary port: mDNS responders answer such "legacy" queries directly to
            // the asker, so there's no need to share port 5353 with the system's own responder.
            sock = java.net.DatagramSocket()
            sock.setSoTimeout(400)
            val q = query("_airplay._tcp.local")
            val want = name.toByteArray(charset("UTF-8"))
            val end = System.currentTimeMillis() + 3000
            var sent = 0
            while (System.currentTimeMillis() < end) {
                if (sent < 3) {
                    sock.send(java.net.DatagramPacket(q, q.size, group, 5353))
                    sent++
                }
                val buf = ByteArray(9000)
                val p = java.net.DatagramPacket(buf, buf.size)
                try {
                    sock.receive(p)
                } catch (e: java.net.SocketTimeoutException) {
                    continue
                }

                if (contains(buf, p.getLength(), want)) return true
            }
            android.util.Log.i("TvHome", "AirPlay check: \"" + name + "\" did not answer")
            return false
        } catch (e: Exception) {
            android.util.Log.w("TvHome", "AirPlay check failed: " + e)
            return true
        } finally {
            if (sock != null) sock.close()
            if (lock!!.isHeld()) lock.release()
        }
    }

    /** A one-question DNS query (PTR, IN). */
    private fun query(qname: String): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        val header = byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0)
        o.write(header, 0, header.size)
        for (label in
            qname.split(("\\.").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
            o.write(label.length)
            o.write(label.toByteArray(), 0, label.length)
        }
        val tail = byteArrayOf(0, 0, 12, 0, 1)
        o.write(tail, 0, tail.size)
        return o.toByteArray()
    }

    private fun contains(buf: ByteArray?, len: Int, want: ByteArray?): Boolean {
        var i = 0
        outer@ while (i + want!!.size <= len) {
            for (j in want.indices) if (buf!![i + j] != want[j]) {
                i++
                continue@outer
            }
            return true
            i++
        }
        return false
    }

    /**
     * Re-applies the current server name: the app restarts its server and announces itself again.
     */
    fun restart(c: Context) {
        val list =
            Intent(PKG + ".LIST_SETTINGS")
                .setClassName(PKG, RECEIVER!!)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        c.sendOrderedBroadcast(
            list,
            null,
            object : BroadcastReceiver() {
                public override fun onReceive(ctx: Context?, i: Intent?) {
                    var name = readName(getResultData())
                    if (name != null)
                        ctx!!
                            .getSharedPreferences("airplay", Context.MODE_PRIVATE)!!
                            .edit()!!
                            .putString("name", name)!!
                            .apply()
                    else
                        name =
                            ctx!!
                                .getSharedPreferences("airplay", Context.MODE_PRIVATE)!!
                                .getString("name", null)
                    if (name == null)
                        name =
                            android.provider.Settings.Global.getString(
                                ctx.getContentResolver(),
                                "device_name",
                            )
                    if (name == null) name = "Android TV"
                    ctx.sendBroadcast(
                        Intent(PKG + ".SET_SETTING")
                            .setClassName(PKG, RECEIVER)
                            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                            .putExtra("key", "server_name")
                            .putExtra("value", name)
                    )
                }
            },
            null,
            0,
            null,
            null,
        )
    }

    /**
     * Reads the receiver's name without changing anything, so the network check knows what to look
     * for.
     */
    fun learnName(c: Context) {
        val list =
            Intent(PKG + ".LIST_SETTINGS")
                .setClassName(PKG, RECEIVER!!)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        c.sendOrderedBroadcast(
            list,
            null,
            object : BroadcastReceiver() {
                public override fun onReceive(ctx: Context?, i: Intent?) {
                    val n = readName(getResultData())
                    if (n != null)
                        ctx!!
                            .getSharedPreferences("airplay", Context.MODE_PRIVATE)!!
                            .edit()!!
                            .putString("name", n)!!
                            .apply()
                }
            },
            null,
            0,
            null,
            null,
        )
    }

    private fun readName(json: String?): String? {
        try {
            return JSONObject(json!!).getJSONObject("server_name").getString("value")
        } catch (e: Exception) {
            return null
        }
    }

    /**
     * When the app is fully stopped: start it silently through its own start-up receiver (no
     * screen).
     */
    private fun launchBriefly(c: Context) {
        android.util.Log.i("TvHome", "AirPlay still hidden; starting it in the background")
        c.sendBroadcast(
            Intent("android.intent.action.QUICKBOOT_POWERON")
                .setClassName(PKG, PKG + ".BootReceiver")
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)
        )
    }
}
