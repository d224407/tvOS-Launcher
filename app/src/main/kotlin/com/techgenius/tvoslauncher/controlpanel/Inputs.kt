package com.techgenius.tvoslauncher.controlpanel

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList

/**
 * TV inputs (HDMI, AV, component, tuner) from Android's TV input framework, and switching to one
 * the way the stock launcher does: VIEW the input's passthrough "channel" so the TV app shows it.
 * Boxes without inputs (e.g. a Mi Box) report none, and the Inputs card and button hide.
 */
object Inputs {
    val K_CARD = "inputs_card"
    val K_BUTTON = "inputs_button"

    /** File/media apps that can browse a USB drive, in order of preference. */
    val USB_APPS: Array<String?> =
        arrayOf<String?>(
            "com.droidlogic.mediacenter",
            "com.droidlogic.FileBrower",
            "com.yunfang.files",
            "nextapp.fx",
            "com.android.documentsui",
        )

    class Input {
        var id: String? = null
        var label: String? = null
        var origLabel: String? = null
        var type: Int = 0
        var passthrough: Boolean = false
        var disconnected: Boolean = false
        var usb: Boolean = false
    }

    fun getInputKey(`in`: Input?): String {
        if (`in` == null) return ""
        if (`in`.id != null && !`in`.id!!.isEmpty()) return `in`.id!!
        if (`in`.origLabel != null && !`in`.origLabel!!.isEmpty()) return `in`.origLabel!!
        return if (`in`.label != null) `in`.label!! else ""
    }

    fun isInputHidden(c: Context?, key: String?): Boolean {
        if (key == null || key.isEmpty()) return false
        return prefs(c!!)!!.getBoolean("hide_" + key, false)
    }

    fun setInputHidden(c: Context?, key: String?, hidden: Boolean) {
        if (key == null || key.isEmpty()) return
        prefs(c!!)!!.edit()!!.putBoolean("hide_" + key, hidden)!!.apply()
    }

    fun getCustomInputLabel(c: Context?, key: String?): String {
        if (key == null || key.isEmpty()) return ""
        return prefs(c!!)!!.getString("label_" + key, "")!!.trim({ it <= ' ' })
    }

    fun setCustomInputLabel(c: Context?, key: String?, customLabel: String?) {
        if (key == null || key.isEmpty()) return
        val trimmed = if (customLabel != null) customLabel.trim({ it <= ' ' }) else ""
        if (trimmed.isEmpty()) {
            prefs(c!!)!!.edit()!!.remove("label_" + key)!!.apply()
        } else {
            prefs(c!!)!!.edit()!!.putString("label_" + key, trimmed)!!.apply()
        }
    }

    fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences("inputs", Context.MODE_PRIVATE)
    }

    fun showCard(c: Context?): Boolean {
        return prefs(c!!)!!.getBoolean(K_CARD, true)
    }

    fun showButton(c: Context?): Boolean {
        return prefs(c!!)!!.getBoolean(K_BUTTON, true)
    }

    /** Hardware inputs in a natural order: HDMI first, then AV and the rest, tuner last. */
    fun list(c: Context?): List<Input?> {
        val raw = listAllRaw(c)
        val out = ArrayList<Input?>()
        for (`in` in raw!!) {
            val key = getInputKey(`in`)
            if (isInputHidden(c, key)) continue
            val customName = getCustomInputLabel(c, key)
            if (!customName.isEmpty()) {
                `in`!!.label = customName
            }
            out.add(`in`)
        }
        return out
    }

    /**
     * Returns all inputs (including hidden ones) for Settings -> Control Panel -> Inputs manager.
     */
    fun listAllForSettings(c: Context?): List<Input?> {
        val all = listAllRaw(c)
        if (all!!.isEmpty()) {
            val fallbacks =
                arrayOf<Array<String?>?>(
                    arrayOf<String?>(
                        "fallback:hdmi1",
                        "HDMI 1",
                        (TvInputInfo.TYPE_HDMI).toString(),
                    ),
                    arrayOf<String?>(
                        "fallback:hdmi2",
                        "HDMI 2",
                        (TvInputInfo.TYPE_HDMI).toString(),
                    ),
                    arrayOf<String?>(
                        "fallback:hdmi3",
                        "HDMI 3",
                        (TvInputInfo.TYPE_HDMI).toString(),
                    ),
                    arrayOf<String?>(
                        "fallback:hdmi4",
                        "HDMI 4",
                        (TvInputInfo.TYPE_HDMI).toString(),
                    ),
                    arrayOf<String?>(
                        "fallback:scart",
                        "SCART",
                        (TvInputInfo.TYPE_SCART).toString(),
                    ),
                    arrayOf<String?>("fallback:av", "AV", (TvInputInfo.TYPE_COMPOSITE).toString()),
                    arrayOf<String?>("fallback:tv", "TV", (TvInputInfo.TYPE_TUNER).toString()),
                )
            for (fb in fallbacks) {
                val `in` = Input()
                `in`.id = fb!![0]
                `in`.origLabel = fb[1]
                `in`.label = fb[1]
                `in`.type = fb[2]?.toIntOrNull() ?: continue
                `in`.passthrough = `in`.type != TvInputInfo.TYPE_TUNER
                all.add(`in`)
            }
        }
        for (`in` in all) {
            if (`in`!!.origLabel == null || `in`.origLabel!!.isEmpty()) {
                `in`.origLabel = `in`.label
            }
            val key = getInputKey(`in`)
            val customName = getCustomInputLabel(c, key)
            if (!customName.isEmpty()) {
                `in`.label = customName
            }
        }
        return all
    }

    /**
     * Returns true for known streaming / IPTV / preview apps that register virtual TYPE_TUNER
     * inputs.
     */
    private fun isVirtualChannelApp(pkg: String?): Boolean {
        if (pkg == null || pkg.isEmpty()) return false
        val p = pkg.lowercase(java.util.Locale.ROOT)
        return (p.contains("google.android.videos") ||
            p.contains("google.android.youtube") ||
            p.contains("pluto") ||
            p.contains("plex") ||
            p.contains("haystack") ||
            p.contains("xumo") ||
            p.contains("mitv") ||
            p.contains("patchwall") ||
            p.contains("videolan") ||
            p.contains("vlc") ||
            p.contains("kodi") ||
            p.contains("tivimate") ||
            p.contains("iptv") ||
            p.contains("netflix") ||
            p.contains("amazon") ||
            p.contains("disney") ||
            p.contains("spotify") ||
            p.contains("twitch") ||
            p.contains("hulu") ||
            p.contains("tubi") ||
            p.contains("rakuten") ||
            p.contains("stremio") ||
            p.contains("jellyfin") ||
            p.contains("emby") ||
            p.contains("smarttube"))
    }

    private fun isSystemTunerInput(c: Context?, info: TvInputInfo?): Boolean {
        if (info == null) return false
        val id = info.getId()
        if (id != null && id.contains("/HW")) return true
        try {
            val si = info.getServiceInfo()
            if (si == null || si.packageName == null) return false
            if (isVirtualChannelApp(si.packageName)) return false
            val ai = c!!.getPackageManager()!!.getApplicationInfo(si.packageName, 0)
            val sysFlags =
                (android.content.pm.ApplicationInfo.FLAG_SYSTEM or
                    android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)
            if ((ai.flags and sysFlags) != 0) {
                return true
            }
        } catch (ignored: Exception) {}

        return false
    }

    private fun listAllRaw(c: Context?): MutableList<Input?>? {
        val out = ArrayList<Input?>()
        val tm: TvInputManager?
        try {
            tm = c!!.getSystemService(Context.TV_INPUT_SERVICE) as TvInputManager?
        } catch (e: Exception) {
            return out
        }

        if (tm == null) return out
        val infos: List<TvInputInfo?>?
        try {
            infos = tm.getTvInputList()
        } catch (e: Exception) {
            return out
        }

        if (infos == null) return out
        val seenIds = java.util.HashSet<String?>()
        for (info in infos) {
            try {
                if (info == null || info.isHidden(c) || info.getParentId() != null) continue
                val passthrough = info.isPassthroughInput()
                val type = info.getType()
                if (!passthrough && type != TvInputInfo.TYPE_TUNER) continue
                // Hardware passthrough inputs (HDMI, SCART, AV/Composite, Component, S-Video, VGA,
                // DVI, DP)
                // are always physical TV ports even on Android 7 OEM TVs (e.g. AWOX, MStar,
                // MediaTek)
                // whose input IDs do not contain "/HW".
                // For TYPE_TUNER, accept "/HW" inputs or built-in system TV tuners while skipping
                // third-party streaming/IPTV channel apps (Mi TV+, Pluto, VLC, etc.).
                if (!passthrough && !isSystemTunerInput(c, info)) continue
                val id = info.getId()
                if (id == null || id.isEmpty() || !seenIds.add(id)) continue

                val `in` = Input()
                `in`.id = id
                `in`.type = type
                `in`.passthrough = passthrough
                val custom = info.loadCustomLabel(c)
                val label = info.loadLabel(c)
                val rawLabel =
                    if ((custom != null && custom.length > 0)) custom.toString()
                    else
                        (if (label != null && label.length > 0) tidy(label.toString(), `in`.type)
                        else defaultLabelForType(c, `in`.type))
                `in`.origLabel = rawLabel
                `in`.label = `in`.origLabel
                try {
                    `in`.disconnected =
                        tm.getInputState(`in`.id!!) == TvInputManager.INPUT_STATE_DISCONNECTED
                } catch (ignored: Exception) {
                    `in`.disconnected = false
                }

                out.add(`in`)
            } catch (ignored: Exception) {
                // skip inputs that can't be read
            }
        }
        java.util.Collections.sort<Input?>(
            out,
            { a, b ->
                if (Integer.compare(rank(a!!), rank(b!!)) != 0) Integer.compare(rank(a), rank(b))
                else a.label!!.compareTo(b.label!!, ignoreCase = true)
            },
        )
        // A plugged-in USB drive shows as its own source (opens the TV's file or media app).
        if (!out.isEmpty() && android.os.Build.VERSION.SDK_INT >= 24) {
            try {
                val sm = c.getSystemService(android.os.storage.StorageManager::class.java)
                for (v in sm!!.getStorageVolumes()) {
                    if (!v!!.isRemovable() || android.os.Environment.MEDIA_MOUNTED != v.getState())
                        continue
                    val `in` = Input()
                    `in`.id = "usb:" + v.getUuid()!!
                    `in`.usb = true
                    val d = v.getDescription(c)
                    `in`.origLabel = if (d == null || d.isEmpty()) "USB" else "USB \u00b7 " + d
                    `in`.label = `in`.origLabel
                    out.add(`in`)
                }
            } catch (ignored: Exception) {
                // no storage info
            }
        }
        return out
    }

    private fun rank(`in`: Input): Int {
        when (`in`.type) {
            TvInputInfo.TYPE_HDMI -> return 0
            TvInputInfo.TYPE_DISPLAY_PORT -> return 1
            TvInputInfo.TYPE_COMPONENT -> return 2
            TvInputInfo.TYPE_COMPOSITE -> return 3
            TvInputInfo.TYPE_SCART -> return 4
            TvInputInfo.TYPE_SVIDEO -> return 5
            TvInputInfo.TYPE_VGA,
            TvInputInfo.TYPE_DVI -> return 6
            TvInputInfo.TYPE_TUNER -> return 9
            else -> return 7
        }
    }

    private fun defaultLabelForType(c: Context?, type: Int): String? {
        when (type) {
            TvInputInfo.TYPE_HDMI -> return "HDMI"
            TvInputInfo.TYPE_SCART -> return "SCART"
            TvInputInfo.TYPE_COMPOSITE -> return "AV"
            TvInputInfo.TYPE_COMPONENT -> return "Component"
            TvInputInfo.TYPE_SVIDEO -> return "S-Video"
            TvInputInfo.TYPE_VGA -> return "VGA"
            TvInputInfo.TYPE_DVI -> return "DVI"
            TvInputInfo.TYPE_DISPLAY_PORT -> return "DisplayPort"
            TvInputInfo.TYPE_TUNER -> return "TV"
            else -> return I18n.resourceString(c, R.string.text_input)
        }
    }

    /** "HDMI1" -> "HDMI 1", "AV1" -> "AV 1", "SCART1" -> "SCART 1"; generic tuners read "TV". */
    private fun tidy(s: String?, type: Int): String {
        val trimmed = if (s == null) "" else s.trim({ it <= ' ' })
        if (type == TvInputInfo.TYPE_TUNER) {
            if (trimmed.isEmpty()) return "TV"
            val u = trimmed.uppercase(java.util.Locale.ROOT)
            if (
                u == "TV" || u.contains("LIVE TV") || u.contains("BUILT-IN") || u.contains("TUNER")
            ) {
                return "TV"
            }
            return trimmed
        }
        if (trimmed.isEmpty()) {
            return if (type == TvInputInfo.TYPE_SCART) "SCART"
            else if (type == TvInputInfo.TYPE_COMPOSITE) "AV"
            else if (type == TvInputInfo.TYPE_COMPONENT) "Component"
            else if (type == TvInputInfo.TYPE_SVIDEO) "S-Video"
            else if (type == TvInputInfo.TYPE_VGA) "VGA" else "Input"
        }
        return trimmed.replace(("^([A-Za-z]+)(\\d+)$").toRegex(), "$1 $2")
    }

    /**
     * Glyph for an input: from its type, or its name when the type is generic (e.g. "USB", "AV").
     */
    fun glyph(`in`: Input): String {
        if (`in`.usb) return "usb"
        when (`in`.type) {
            TvInputInfo.TYPE_TUNER -> return "antenna"
            TvInputInfo.TYPE_HDMI -> return "hdmi"
            TvInputInfo.TYPE_COMPOSITE -> return "av"
            TvInputInfo.TYPE_COMPONENT -> return "component"
            TvInputInfo.TYPE_SVIDEO -> return "svideo"
            TvInputInfo.TYPE_SCART -> return "scart"
            TvInputInfo.TYPE_VGA,
            TvInputInfo.TYPE_DVI -> return "vga"
            TvInputInfo.TYPE_DISPLAY_PORT -> return "displayport"
            else -> {}
        }
        val l = `in`.label!!.uppercase(java.util.Locale.ROOT)
        if (l.contains("USB") || l.contains("MEDIA")) return "usb"
        if (l.contains("HDMI")) return "hdmi"
        if (l.startsWith("AV") || l.contains("COMPOSITE")) return "av"
        if (l.contains("YPBPR") || l.contains("COMPONENT")) return "component"
        if (l.contains("VGA") || l.contains("PC")) return "vga"
        if (l.contains("SCART")) return "scart"
        if (l.contains("TV") || l.contains("DTV") || l.contains("ATV")) return "antenna"
        return "input"
    }

    /** Switches the TV to the input. Returns false when no app can show it. */
    fun open(c: Context?, `in`: Input): Boolean {
        if (`in`.usb) {
            for (pkg in USB_APPS) {
                var l = c!!.getPackageManager()!!.getLeanbackLaunchIntentForPackage(pkg!!)
                if (l == null) l = c.getPackageManager()!!.getLaunchIntentForPackage(pkg)
                if (l != null) {
                    c.startActivity(l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return true
                }
            }
            return false
        }
        val uri =
            if (`in`.passthrough) TvContract.buildChannelUriForPassthroughInput(`in`.id)
            else TvContract.buildChannelsUriForInput(`in`.id)
        val i =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(
                    uri,
                    if (`in`.passthrough) TvContract.Channels.CONTENT_ITEM_TYPE
                    else TvContract.Channels.CONTENT_TYPE,
                )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            c!!.startActivity(i)
            return true
        } catch (e: Exception) {
            try {
                c!!.startActivity(
                    Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return true
            } catch (e2: Exception) {
                // Fallback for Android 7 / OEM Live TV apps (MStar, AWOX, MediaTek) that expect
                // Channels.CONTENT_URI or launching the TvInputInfo's host TV app with
                // EXTRA_INPUT_ID.
                if (!`in`.passthrough) {
                    try {
                        val tvIntent =
                            Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI)
                                .putExtra(TvInputInfo.EXTRA_INPUT_ID, `in`.id)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        c!!.startActivity(tvIntent)
                        return true
                    } catch (ignored: Exception) {}
                }
                try {
                    val tm = c!!.getSystemService(Context.TV_INPUT_SERVICE) as TvInputManager?
                    val info = if (tm != null) tm.getTvInputInfo(`in`.id!!) else null
                    if (
                        info != null &&
                            info.getServiceInfo() != null &&
                            info.getServiceInfo()!!.packageName != null
                    ) {
                        val pkg = info.getServiceInfo()!!.packageName
                        var l = c.getPackageManager()!!.getLeanbackLaunchIntentForPackage(pkg)
                        if (l == null) l = c.getPackageManager()!!.getLaunchIntentForPackage(pkg)
                        if (l != null) {
                            l.putExtra(TvInputInfo.EXTRA_INPUT_ID, `in`.id)
                            l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            c.startActivity(l)
                            return true
                        }
                    }
                } catch (ignored: Exception) {}

                return false
            }
        }
    }
}
