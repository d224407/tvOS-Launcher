package com.techgenius.tvoslauncher.profile

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import org.json.JSONArray
import org.json.JSONObject

/**
 * Launcher profiles (like Apple TV's "Who's watching?"). Each profile keeps its own home layout
 * (order, hidden apps), background, top-shelf tab and Continue Watching list. No lock. The first
 * profile ("p1") uses the original storage, so nothing is lost when profiles are added.
 */
object Profiles {

    /** At most three profiles. */
    val MAX = 3

    /** Avatar emoji; each profile's must be unique. */
    val EMOJIS: Array<String?> =
        arrayOf<String?>(
            "\uD83D\uDE00",
            "\uD83D\uDE0E",
            "\uD83E\uDD20",
            "\uD83E\uDD73",
            "\uD83E\uDD8A",
            "\uD83D\uDC3C",
            "\uD83D\uDC2F",
            "\uD83E\uDD81",
            "\uD83D\uDC38",
            "\uD83D\uDC35",
            "\uD83D\uDC28",
            "\uD83E\uDD84",
            "\uD83D\uDC36",
            "\uD83D\uDC31",
            "\uD83D\uDC3B",
            "\uD83D\uDC30",
            "\uD83D\uDC7B",
            "\uD83E\uDD16",
            "\uD83D\uDC7D",
            "\uD83C\uDF83",
        )
    val EMOJI_NAME_RESOURCES: IntArray =
        intArrayOf(
            R.string.profile_emoji_grin,
            R.string.profile_emoji_cool,
            R.string.profile_emoji_cowboy,
            R.string.profile_emoji_party,
            R.string.profile_emoji_fox,
            R.string.profile_emoji_panda,
            R.string.profile_emoji_tiger,
            R.string.profile_emoji_lion,
            R.string.profile_emoji_frog,
            R.string.profile_emoji_monkey,
            R.string.profile_emoji_koala,
            R.string.profile_emoji_unicorn,
            R.string.profile_emoji_dog,
            R.string.profile_emoji_cat,
            R.string.profile_emoji_bear,
            R.string.profile_emoji_bunny,
            R.string.profile_emoji_ghost,
            R.string.profile_emoji_robot,
            R.string.profile_emoji_alien,
            R.string.profile_emoji_pumpkin,
        )

    /** Monogram gradients (top, bottom), Apple-style. */
    /** Pastel avatar discs (Apple's profile bubbles), with darker initials. {background, text} */
    val COLORS: Array<IntArray?> =
        arrayOf<IntArray?>(
            intArrayOf(-0x56270b, -0xe0a57e), // sky
            intArrayOf(-0x74631, -0x75d5af), // pink
            intArrayOf(-0x4b173e, -0xe194c6), // mint
            intArrayOf(-0x91a66, -0x85a5f9), // lemon
            intArrayOf(-0x2c3b09, -0xb4d167), // lavender
            intArrayOf(-0x3058, -0x75baee), // peach
            intArrayOf(-0x26231d, -0xc5c2bb),
        ) // silver
    val COLOR_NAME_RESOURCES: IntArray =
        intArrayOf(
            R.string.profile_color_sky,
            R.string.profile_color_pink,
            R.string.profile_color_mint,
            R.string.profile_color_lemon,
            R.string.profile_color_lavender,
            R.string.profile_color_peach,
            R.string.profile_color_silver,
        )

    fun canAdd(c: Context?): Boolean {
        return list(c).size < MAX
    }

    fun switchLabel(c: Context?, name: String?): String? {
        var label: String? = (name).toString()
        if (label!!.isEmpty()) return I18n.resourceString(c, R.string.profile_switch_to_empty)
        if (label == "Manual Setup")
            return I18n.resourceString(c, R.string.profile_switch_to_manual_setup)
        label = I18n.profileName(c, label)
        return I18n.resourceString(c, R.string.profile_switch_to, label)
    }

    class Profile {
        var id: String? = null
        var name: String? = null
        var emoji: String? = ""
        var color: Int = 0
    }

    /** Emoji not used by any profile other than `exceptId`. */
    fun freeEmojis(c: Context?, exceptId: String?): List<String?> {
        val used = java.util.HashSet<String?>()
        for (p in list(c)) if (p!!.id != exceptId) used.add(p.emoji)
        val out = ArrayList<String?>()
        for (e in EMOJIS) if (!used.contains(e)) out.add(e)
        return out
    }

    fun emojiName(c: Context?, e: String?): String? {
        for (i in EMOJIS.indices) {
            if (EMOJIS[i] == e) return I18n.resourceString(c, EMOJI_NAME_RESOURCES[i])
        }
        return ""
    }

    fun colorNames(c: Context?): Array<String?> {
        val names = arrayOfNulls<String?>(COLOR_NAME_RESOURCES.size)
        for (i in names.indices) names[i] = I18n.resourceString(c, COLOR_NAME_RESOURCES[i])
        return names
    }

    fun store(c: Context): SharedPreferences? {
        return c.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    }

    fun list(c: Context?): MutableList<Profile?> {
        val out = ArrayList<Profile?>()
        try {
            val a = JSONArray(store(c!!)!!.getString("list", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val p = Profile()
                p.id = o!!.getString("id")
                p.name = o.getString("name")
                p.color = o.optInt("color", 0)
                p.emoji = o.optString("emoji", "")
                out.add(p)
            }
        } catch (ignored: Exception) {}

        if (out.isEmpty()) {
            val p1 = Profile()
            p1.id = "p1"
            p1.name = "Person 1"
            p1.color = 0
            out.add(p1)
        }
        var fixed = false
        val used = java.util.HashSet<String?>()
        for (p in out) {
            if (p!!.emoji!!.isEmpty() || used.contains(p.emoji)) {
                for (e in EMOJIS) {
                    if (!used.contains(e) && !emojiTakenLater(out, p, e)) {
                        p.emoji = e
                        fixed = true
                        break
                    }
                }
            }
            used.add(p.emoji)
        }
        if (fixed || store(c!!)!!.getString("list", "")!!.isEmpty()) save(c, out)
        return out
    }

    private fun emojiTakenLater(ps: List<Profile?>, self: Profile?, e: String?): Boolean {
        var after = false
        for (p in ps) {
            if (p == self) {
                after = true
                continue
            }
            if (after && e == p!!.emoji) return true
        }
        return false
    }

    fun save(c: Context?, ps: List<Profile?>?) {
        val a = JSONArray()
        try {
            for (p in ps!!) {
                a.put(
                    JSONObject()
                        .put("id", p!!.id)
                        .put("name", p.name)
                        .put("color", p.color)
                        .put("emoji", p.emoji)
                )
            }
        } catch (ignored: Exception) {}

        store(c!!)!!.edit()!!.putString("list", a.toString())!!.apply()
    }

    fun current(c: Context?): Profile? {
        val id = store(c!!)!!.getString("current", "p1")
        val ps = list(c)
        for (p in ps) if (p!!.id == id) return p
        return ps.get(0)
    }

    fun setCurrent(c: Context?, id: String?) {
        store(c!!)!!.edit()!!.putString("current", id)!!.apply()
    }

    fun add(c: Context?, name: String?): Profile? {
        val ps = list(c)
        if (ps.size >= MAX) return null
        var n = 1
        for (p in ps) {
            try {
                n = Math.max(n, Integer.parseInt(p!!.id!!.substring(1)) + 1)
            } catch (ignored: NumberFormatException) {}
        }
        val p = Profile()
        p.id = "p" + n
        p.name = name
        p.color = ps.size % COLORS.size
        val used = java.util.HashSet<String?>()
        for (x in ps) used.add(x!!.emoji)
        for (e in EMOJIS) {
            if (!used.contains(e)) {
                p.emoji = e
                break
            }
        }
        ps.add(p)
        save(c, ps)
        return p
    }

    fun update(c: Context?, changed: Profile?) {
        val ps = list(c)
        for (p in ps) {
            if (p!!.id == changed!!.id) {
                p.name = changed.name
                p.color = changed.color
                p.emoji = changed.emoji
            }
        }
        save(c, ps)
    }

    /** Removes a profile and its layout and Continue Watching data (never the last profile). */
    fun delete(c: Context?, id: String?) {
        val ps = list(c)
        if (ps.size <= 1) return
        val keep = ArrayList<Profile?>()
        for (p in ps) if (p!!.id != id) keep.add(p)
        save(c, keep)
        PinLock.clearProfilePin(c, id)
        c!!.getSharedPreferences(prefsName(id!!), Context.MODE_PRIVATE)!!.edit()!!.clear()!!.apply()
        java.io.File(c.getFilesDir(), continueFile(id)).delete()
        if (current(c)!!.id == id || store(c)!!.getString("current", "p1") == id)
            setCurrent(c, keep.get(0)!!.id)
    }

    fun askOnWake(c: Context?): Boolean {
        return store(c!!)!!.getBoolean("ask_on_wake", false)
    }

    fun setAskOnWake(c: Context?, on: Boolean) {
        store(c!!)!!.edit()!!.putBoolean("ask_on_wake", on)!!.apply()
    }

    fun prefsName(id: String): String {
        return if (id == "p1") "home" else "home_" + id
    }

    fun continueFile(id: String): String {
        return if (id == "p1") "continue.json" else "continue_" + id + ".json"
    }

    /** Layout/background preferences of the current profile. */
    fun homePrefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(prefsName(current(c)!!.id!!), Context.MODE_PRIVATE)
    }

    fun initials(name: String): String {
        val parts =
            name
                .trim({ it <= ' ' })
                .split(("\\s+").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()
        val sb = StringBuilder()
        for (p in parts) {
            if (!p.isEmpty() && sb.length < 2) sb.appendCodePoint(p.codePointAt(0))
        }
        return if (sb.length == 0) "?" else sb.toString().uppercase(java.util.Locale.getDefault())
    }

    /** Profile bubble: pastel disc with the profile's emoji (initials as a fallback). */
    fun avatar(c: Context?, p: Profile, size: Int): Bitmap? {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val g = COLORS[Math.max(0, Math.min(COLORS.size - 1, p.color))]
        paint.setColor(g!![0])
        val r = size / 2f
        cv.drawCircle(r, r, r, paint)
        paint.setColor(g[1])
        paint.setTextAlign(Paint.Align.CENTER)
        val t: String?
        if (!p.emoji!!.isEmpty()) {
            t = p.emoji
            paint.setTypeface(android.graphics.Typeface.DEFAULT)
            paint.setTextSize(size * 0.56f)
        } else {
            t = initials(p.name!!)
            paint.setTypeface(Ui.font(c, "semibold"))
            paint.setTextSize(size * (if (t.length > 1) 0.38f else 0.46f))
        }
        val fm = paint.getFontMetrics()
        cv.drawText(t!!, r, r - (fm!!.ascent + fm.descent) / 2f, paint)
        return b
    }
}
