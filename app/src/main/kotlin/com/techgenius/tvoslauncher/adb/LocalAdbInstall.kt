package com.techgenius.tvoslauncher.adb

import android.content.Context
import android.provider.Settings
import android.util.Base64
import com.techgenius.tvoslauncher.adb.LocalAdb.AdbInstallResult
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

@Throws(Exception::class)
internal fun LocalAdb.createAdbInstallSession(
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

internal fun LocalAdb.classifyAdbInstallFailure(raw: String?): AdbInstallResult {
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
    val upper = s.uppercase(java.util.Locale.US)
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
