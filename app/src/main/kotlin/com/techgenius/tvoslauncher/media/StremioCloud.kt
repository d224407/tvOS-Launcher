package com.techgenius.tvoslauncher.media

import android.content.Context
import android.net.Uri
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stremio account access for the dock's "continue watching" popup.
 *
 * Sign-in uses link.stremio.com, the same "link a device" flow Stremio's own TV app uses: the TV
 * shows a code, the phone opens the link and signs in, and the TV receives the session key. Only
 * that key is stored. Continue watching is read from the account's library (the same data the
 * Stremio app syncs), using Stremio's own rule for what counts as "continue watching".
 *
 * Endpoints are the ones stremio-core (Stremio's open-source app core) calls. They aren't a
 * documented public API and could change.
 */
class StremioCloud(c: Context?) : WatchCloud(c!!, PREFS) {

    public override fun isSignedIn(): Boolean {
        return !prefs!!.getString(K_AUTH, "")!!.isEmpty()
    }

    public override fun name(): String {
        return "Stremio"
    }

    public override fun ownsPackage(pkg: String?): Boolean {
        return pkg != null && pkg.startsWith("com.stremio.")
    }

    public override fun defaultPackage(): String? {
        return Suggestions.STREMIO.pkg
    }

    /**
     * stremio:///detail/{type}/{id}/{videoId}: for a show this opens the episode that was being
     * watched (its stream list), for a movie the movie's streams.
     */
    public override fun deepLinks(it: WatchCloud.Item): List<String?> {
        val video = if (it.videoId == null || it.videoId!!.isEmpty()) it.contentId else it.videoId
        return listOf<String?>(
            ("stremio:///detail/" +
                Uri.encode(it.type) +
                "/" +
                Uri.encode(it.contentId, ":") +
                "/" +
                Uri.encode(video, ":"))
        )
    }

    public override fun popupPrefKey(): String {
        return "stremio_popup"
    }

    @Synchronized
    public override fun signOut() {
        val auth = prefs!!.getString(K_AUTH, "")
        if (!auth!!.isEmpty()) {
            try {
                post(API + "logout", JSONObject().put("authKey", auth))
            } catch (ignored: Exception) {
                // Signing out locally is what matters.
            }
        }
        val e = prefs.edit()!!.remove(K_AUTH)
        clearCache(e!!)
        e.apply()
    }

    // ------------------------------------------------------------------ QR login

    @Throws(Exception::class)
    public override fun startQrLogin(deviceName: String?): WatchCloud.QrLogin {
        val r = JSONObject(WatchCloud.get(LINK + "create?type=Create")).optJSONObject("result")
        if (r == null || r.optString("code", "").isEmpty()) {
            throw IllegalStateException("Stremio returned no link code")
        }
        val l = WatchCloud.QrLogin()
        l.userCode = r.getString("code")
        l.deviceCode = l.userCode
        l.verificationUrl = "https://link.stremio.com"
        l.qrUrl = r.optString("link", l.verificationUrl + "/" + l.userCode)
        l.intervalMs = 3_000L
        // The server doesn't say how long a code lives and answers "pending" and "unknown code"
        // the same way, so ask for a fresh code every few minutes.
        l.expiresAt = System.currentTimeMillis() + 5 * 60_000L
        return l
    }

    @Synchronized
    @Throws(Exception::class)
    public override fun pollQrLogin(l: WatchCloud.QrLogin): Boolean {
        if (l.expired()) throw WatchCloud.QrExpiredException("expired")
        val o = JSONObject(WatchCloud.get(LINK + "read?type=Read&code=" + Uri.encode(l.deviceCode)))
        val r = o.optJSONObject("result")
        val auth = if (r != null) r.optString("authKey", "") else ""
        if (!auth.isEmpty()) {
            prefs!!.edit()!!.putString(K_AUTH, auth)!!.apply()
            return true
        }
        val err = o.optJSONObject("error")
        if (err != null && err.optInt("code") != LINK_PENDING) {
            throw IllegalStateException("Stremio link: " + err.optString("message"))
        }
        return false // still waiting
    }

    // ------------------------------------------------------------------ continue watching

    @Throws(Exception::class)
    public override fun continueWatching(profile: Int, max: Int): List<WatchCloud.Item?> {
        val lib = recentLibrary()
        var out: MutableList<WatchCloud.Item?> = ArrayList<WatchCloud.Item?>()
        val mtimes = ArrayList<Long>()
        for (i in 0 until lib.length()) {
            val o = lib.optJSONObject(i)
            if (o == null || !inContinueWatching(o)) continue
            val st = o.optJSONObject("state")
            val it = WatchCloud.Item()
            it.contentId = o.optString("_id", "")
            it.type = o.optString("type", "movie")
            it.title = o.optString("name", "")
            it.poster = if (o.isNull("poster")) "" else o.optString("poster", "")
            it.videoId = if (st!!.isNull("video_id")) "" else st.optString("video_id", "")
            it.position = st.optLong("timeOffset")
            it.duration = st.optLong("duration")
            // Stremio sets the offset to 1 ms when it moves on to the next, unstarted episode.
            it.upNext = it.position <= 1_000L
            if (it.upNext) it.position = 0
            val mtime = time(o.opt("_mtime"))
            val watched = time(st.opt("lastWatched"))
            it.lastWatched = if (watched > 0) watched else mtime
            episode(it)
            if (it.contentId!!.isEmpty()) continue
            // Newest first by modification time, like Stremio's own continue watching row.
            var at = 0
            while (at < mtimes.size && mtimes.get(at) >= mtime) at++
            out.add(at, it)
            mtimes.add(at, mtime)
        }
        if (out.size > max) out = ArrayList<Item?>(out.subList(0, max))
        saveCache(profile, out)
        return out
    }

    /**
     * The most recently changed library items. datastoreMeta lists every item's id and change time
     * (small); then only the newest ones are fetched in full, instead of the whole library.
     */
    @Throws(Exception::class)
    private fun recentLibrary(): JSONArray {
        var ids: JSONArray? = JSONArray()
        try {
            val meta =
                call("datastoreMeta", JSONObject().put("collection", "libraryItem")) as JSONArray?
            val sortedIds = ArrayList<String?>()
            val times = ArrayList<Long>()
            for (i in 0 until meta!!.length()) {
                val m = meta.optJSONArray(i)
                if (m == null || m.length() < 2) continue
                val t = time(m.opt(1))
                var at = 0
                while (at < times.size && times.get(at) >= t) at++
                if (at >= RECENT_ITEMS) continue
                sortedIds.add(at, m.optString(0))
                times.add(at, t)
                if (sortedIds.size > RECENT_ITEMS) {
                    sortedIds.removeAt(RECENT_ITEMS)
                    times.removeAt(RECENT_ITEMS)
                }
            }
            for (id in sortedIds) ids!!.put(id)
        } catch (e: WatchCloud.NotSignedInException) {
            throw e
        } catch (e: Exception) {
            // Unexpected meta format: fall back to the whole library below.
            ids = null
        }

        if (ids != null && ids.length() == 0) return JSONArray()
        val body =
            JSONObject()
                .put("collection", "libraryItem")
                .put("ids", if (ids != null) ids else JSONArray())
                .put("all", ids == null)
        val r = call("datastoreGet", body)
        return if (r is JSONArray) (r as JSONArray?)!! else JSONArray()
    }

    // ------------------------------------------------------------------ HTTP

    /** api.strem.io call with the session key. Returns the "result" value. */
    @Throws(Exception::class)
    private fun call(method: String?, body: JSONObject?): Any? {
        val auth = prefs!!.getString(K_AUTH, "")
        if (auth!!.isEmpty()) throw WatchCloud.NotSignedInException("Stremio")
        val o = JSONObject(post(API + method!!, body!!.put("authKey", auth)))
        val err = o.optJSONObject("error")
        if (err != null) {
            if (err.optInt("code") == SESSION_GONE) {
                // Signed out elsewhere (or the key was revoked): show the QR again.
                val e = prefs.edit()!!.remove(K_AUTH)
                clearCache(e!!)
                e.apply()
                throw WatchCloud.NotSignedInException("Stremio")
            }
            throw IllegalStateException("Stremio " + method + ": " + err.optString("message"))
        }
        return o.opt("result")
    }

    companion object {

        private val API = "https://api.strem.io/api/"
        private val LINK = "https://link.stremio.com/api/v2/"
        val PREFS = "stremio_cloud"
        private val K_AUTH = "auth_key"
        /**
         * Only the most recently changed library items can be in continue watching; fetch just
         * those.
         */
        private val RECENT_ITEMS = 60
        /** link.stremio.com error code while a code is waiting (and for unknown codes). */
        private val LINK_PENDING = 101
        /** api.strem.io error code for an unknown/expired session key. */
        private val SESSION_GONE = 1

        /**
         * Stremio's rule (stremio-core LibraryItem::is_in_continue_watching): a real library item
         * (or one just watched without adding it) with a playback position. Live channels are
         * skipped.
         */
        private fun inContinueWatching(o: JSONObject): Boolean {
            val st = o.optJSONObject("state")
            if (st == null) return false
            val type = o.optString("type", "")
            if (type == "other" || type == "tv") return false
            val hints = o.optJSONObject("behaviorHints")
            if (hints != null && hints.optBoolean("isLive", false)) return false
            val removed = o.optBoolean("removed", false)
            val temp = o.optBoolean("temp", false)
            return (!removed || temp) && st.optLong("timeOffset") > 0
        }

        /** Season/episode from the video id: "tt0903747:2:4" -> S2 E4, "kitsu:123:5" -> E5. */
        private fun episode(it: WatchCloud.Item) {
            if (it.videoId!!.isEmpty() || !it.videoId!!.startsWith(it.contentId!! + ":")) return
            val parts =
                it.videoId!!
                    .substring(it.contentId!!.length + 1)
                    .split((":").toRegex())
                    .dropLastWhile({ it.isEmpty() })
                    .toTypedArray()
            try {
                if (parts.size == 2) {
                    it.season = Integer.parseInt(parts[0])
                    it.episode = Integer.parseInt(parts[1])
                } else if (parts.size == 1) {
                    it.episode = Integer.parseInt(parts[0])
                }
            } catch (ignored: NumberFormatException) {
                it.episode = -1
                it.season = it.episode
            }
        }

        /**
         * Stremio times are ISO-8601 strings ("2026-11-02T20:15:31.123Z") or epoch milliseconds.
         */
        private fun time(v: Any?): Long {
            if (v is Number) return (v as Number).toLong()
            if (!(v is String) || (v as String).isEmpty()) return 0
            val s = v as String?
            try {
                val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                f.setTimeZone(TimeZone.getTimeZone("UTC")!!)
                var t = f.parse(s!!)!!.getTime() // parses the leading part; fraction + "Z" follow
                val dot = s.indexOf('.', 19)
                if (dot == 19) {
                    var end = dot + 1
                    while (end < s.length && end < dot + 4 && Character.isDigit(s.get(end))) end++
                    val ms = (s.substring(dot + 1, end) + "000").substring(0, 3)
                    t += Integer.parseInt(ms).toLong()
                }
                return t
            } catch (e: Exception) {
                return 0
            }
        }

        @Throws(Exception::class)
        private fun post(url: String?, body: JSONObject): String {
            val con = URL(url).openConnection() as HttpURLConnection?
            try {
                con!!.setRequestMethod("POST")
                con.setConnectTimeout(10000)
                con.setReadTimeout(20000)
                con.setDoOutput(true)
                con.setRequestProperty("Content-Type", "application/json")
                con.setRequestProperty("Accept", "application/json")
                con.getOutputStream()!!.use({ os ->
                    os.write(body.toString().toByteArray(StandardCharsets.UTF_8))
                })
                val code = con.getResponseCode()
                val `in` = if (code < 400) con.getInputStream() else con.getErrorStream()
                val text = if (`in` == null) "" else WatchCloud.read(`in`)
                if (code < 200 || code >= 300) throw WatchCloud.HttpException(code, text)
                return text
            } finally {
                con!!.disconnect()
            }
        }
    }
}
