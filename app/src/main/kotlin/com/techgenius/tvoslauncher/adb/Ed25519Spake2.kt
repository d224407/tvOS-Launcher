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

internal class Ed25519Spake2 @Throws(Exception::class) constructor(password: ByteArray?) {

    internal val privateKey: BigInteger?
    internal val passwordScalar: BigInteger?
    internal val passwordHash: ByteArray?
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

    internal class Pt(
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
        internal val P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        internal val L =
            BigInteger.ONE.shiftLeft(252)
                .add(BigInteger("27742317777372353535851937790883648493"))
        internal val D =
            BigInteger.valueOf(-121665)
                .multiply(BigInteger.valueOf(121666).modInverse(P))
                .mod(P)
        internal val D2 = D.shiftLeft(1).mod(P)
        internal val SQRT_M1 =
            BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
        internal val EXP_P5_8 = P.subtract(BigInteger.valueOf(5)).shiftRight(3)

        // Ed25519 base point B
        internal val BASE =
            Pt.fromAffine(
                BigInteger(
                    "15112221349535400772501151409588531511454012693041857206046113283949847762202"
                ),
                BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P),
            )

        // BoringSSL SPAKE2 M & N points (verbatim from BoringSSL
        // crypto/curve25519/spake25519.cc)
        internal val POINT_M =
            Pt.fromAffine(
                BigInteger(
                    "31406539342727633121250288103050113562375374900226415211311216773867585644232"
                ),
                BigInteger(
                    "21177308356423958466833845032658859666296341766942662650232962324899758529114"
                ),
            )
        internal val POINT_N =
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
        internal val CLIENT_NAME = "adb pair client\u0000".toByteArray(StandardCharsets.US_ASCII)
        internal val SERVER_NAME = "adb pair server\u0000".toByteArray(StandardCharsets.US_ASCII)

        internal fun updateLenPrefixed(md: MessageDigest?, data: ByteArray) {
            val lenLe = ByteArray(8)
            var l = data.size.toLong()
            for (i in 0..7) {
                lenLe[i] = (l and 0xFF).toByte()
                l = l ushr 8
            }
            md!!.update(lenLe)
            md.update(data)
        }

        internal fun fromLittleEndianUnsigned(le: ByteArray): BigInteger {
            val be = ByteArray(le.size)
            for (i in le.indices) be[i] = le[le.size - 1 - i]
            return BigInteger(1, be)
        }
    }
}
