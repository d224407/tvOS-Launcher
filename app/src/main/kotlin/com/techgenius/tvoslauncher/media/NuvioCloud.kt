package com.techgenius.tvoslauncher.media

import android.content.Context
import android.net.Uri
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import java.util.LinkedHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Nuvio Cloud account access for the dock's "continue watching" popup. Sign-in is the same QR /
 * device flow the Nuvio TV app uses, so no email or password is ever stored here — only the session
 * tokens. Every method blocks: call them off the UI thread.
 *
 * Endpoints: https://nuvio.tv/docs (public API). The three QR-login calls are not in the public
 * docs (same ones the Nuvio TV app and the Home Assistant integration use) and could change.
 */
class NuvioCloud(c: Context?) : WatchCloud(c!!, PREFS) {

    /** Positive "next episode" lookups ("tt123:2:5" -> next item); an aired episode stays aired. */
    private val nextUpCache = HashMap<String?, WatchCloud.Item?>()

    public override fun name(): String {
        return "Nuvio"
    }

    public override fun ownsPackage(pkg: String?): Boolean {
        return isNuvioApp(ctx, pkg)
    }

    public override fun defaultPackage(): String {
        val pkg = installedApp(ctx)
        return if (pkg != null) pkg else OFFICIAL_PKG
    }

    public override fun deepLinks(it: WatchCloud.Item): List<String?> {
        return titleLinks(it.isSeries, it.contentId)
    }

    public override fun popupPrefKey(): String {
        return "nuvio_popup"
    }

    public override fun isSignedIn(): Boolean {
        return !prefs!!.getString(K_REFRESH, "")!!.isEmpty()
    }

    /** Nuvio profile 1..6 whose progress is shown. Profile 1 is the main profile. */
    public override fun profile(): Int {
        return prefs!!.getInt(K_PROFILE, 1)
    }

    public override fun setProfile(index: Int) {
        prefs!!.edit()!!.putInt(K_PROFILE, Math.max(1, Math.min(MAX_PROFILES, index)))!!.apply()
    }

    /** The account's profiles, sorted by index. Also cached for instant display next time. */
    @Throws(Exception::class)
    public override fun profiles(): List<WatchCloud.Profile?> {
        val a = JSONArray(rpc("sync_pull_profiles", JSONObject()))
        val out = ArrayList<WatchCloud.Profile?>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o == null) continue
            val idx = o.optInt("profile_index", -1)
            if (idx < 1 || idx > MAX_PROFILES) continue
            val p = WatchCloud.Profile()
            p.index = idx
            p.name = if (o.isNull("name")) "" else o.optString("name", "").trim({ it <= ' ' })
            out.add(p)
        }
        java.util.Collections.sort<Profile?>(out, { x, y -> Integer.compare(x!!.index, y!!.index) })
        val cache = JSONArray()
        for (p in out) cache.put(JSONObject().put("i", p!!.index).put("n", p.name))
        prefs!!.edit()!!.putString(K_PROFILES, cache.toString())!!.apply()
        return out
    }

    public override fun loadProfilesCache(): List<WatchCloud.Profile?> {
        val out = ArrayList<WatchCloud.Profile?>()
        try {
            val a = JSONArray(prefs!!.getString(K_PROFILES, "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val p = WatchCloud.Profile()
                p.index = o!!.getInt("i")
                p.name = o.optString("n", "")
                out.add(p)
            }
        } catch (ignored: Exception) {}

        return out
    }

    @Synchronized
    public override fun signOut() {
        val access = prefs!!.getString(K_ACCESS, "")
        if (!access!!.isEmpty()) {
            try {
                // scope=local ends only this launcher's session. The default ("global") would
                // also sign the Nuvio apps out on every device.
                post("/auth/v1/logout?scope=local", null, access)
            } catch (ignored: Exception) {
                // Signing out locally is what matters.
            }
        }
        val e =
            prefs
                .edit()!!
                .remove(K_ACCESS)!!
                .remove(K_REFRESH)!!
                .remove(K_EXPIRES)!!
                .remove(K_PROFILES)
        clearCache(e!!)
        e.apply()
    }

    // ------------------------------------------------------------------ QR login

    @Throws(Exception::class)
    public override fun startQrLogin(deviceName: String?): WatchCloud.QrLogin {
        val raw = ByteArray(24)
        SecureRandom().nextBytes(raw)
        val nonce =
            Base64.encodeToString(raw, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        val body =
            JSONObject()
                .put("p_device_nonce", nonce)
                .put("p_redirect_base_url", "https://nuvio.tv/link")
                .put("p_device_type", "tv")
                .put("p_device_name", deviceName)
        val o =
            JSONArray(post("/rest/v1/rpc/start_device_login_session", body, null)).optJSONObject(0)
        if (o == null) throw IllegalStateException("Nuvio returned no login session")

        val l = WatchCloud.QrLogin()
        l.nonce = nonce
        l.deviceCode = o.getString("device_code")
        l.userCode = o.getString("user_code")
        l.verificationUrl = o.optString("verification_uri", "https://nuvio.tv/link")
        val complete = o.optString("verification_uri_complete", "")
        l.qrUrl = if (complete.isEmpty()) l.verificationUrl + "?code=" + l.userCode else complete
        l.intervalMs = Math.max(2, o.optLong("poll_interval_seconds", 3)) * 1000L
        // The server's codes last 5 minutes; it also reports "expired" itself when polled.
        l.expiresAt = System.currentTimeMillis() + 5 * 60_000L - 5_000L
        return l
    }

    @Synchronized
    @Throws(Exception::class)
    public override fun pollQrLogin(l: WatchCloud.QrLogin): Boolean {
        if (l.expired()) throw WatchCloud.QrExpiredException("expired")
        val body = JSONObject().put("p_code", l.deviceCode).put("p_device_nonce", l.nonce)
        val s = JSONArray(post("/rest/v1/rpc/poll_tv_login_session", body, null)).optJSONObject(0)
        if (s == null) return false
        val next = s.optLong("poll_interval_seconds", 0)
        if (next > 0) l.intervalMs = Math.max(2, next) * 1000L

        val status = s.optString("status", "").lowercase()
        if ("approved" == status) {
            val ex = JSONObject().put("code", l.deviceCode).put("device_nonce", l.nonce)
            saveSession(JSONObject(post("/functions/v1/tv-logins-exchange", ex, null)))
            return true
        }
        if ("expired" == status || "used" == status || "cancelled" == status) {
            throw WatchCloud.QrExpiredException(status)
        }
        return false // "pending"
    }

    // ------------------------------------------------------------------ continue watching

    /**
     * The same row the Nuvio app shows, with title + poster filled in (see [.enrich]). Follows the
     * app's rules (NuvioTV HomeViewModelContinueWatching):
     * - Per title only its most recent entry counts (ties, e.g. a season marked watched at once:
     *   the highest episode). An older half-watched episode never comes back once a later one was
     *   finished. Episodes marked watched (watched_items) count as finished entries too.
     * - That entry not finished (under 90%): a resume card.
     * - A show whose latest entry is finished: an "Up next" card for the episode after the furthest
     *   finished one, once it has aired. Finished movies and shows drop out.
     */
    @Throws(Exception::class)
    public override fun continueWatching(profile: Int, max: Int): List<WatchCloud.Item?> {
        val body = JSONObject().put("p_profile_id", profile).put("p_limit", 200)
        val rows = JSONArray(rpc("sync_pull_watch_progress", body))

        val latest = LinkedHashMap<String?, WatchCloud.Item?>()
        val furthestFinished = HashMap<String?, WatchCloud.Item?>()
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            val it = WatchCloud.Item()
            it.contentId = o!!.optString("content_id", "")
            it.type = normalizeType(o.optString("content_type", "movie"))
            it.videoId = o.optString("video_id", it.contentId!!)
            it.season = if (o.isNull("season")) -1 else o.optInt("season", -1)
            it.episode = if (o.isNull("episode")) -1 else o.optInt("episode", -1)
            it.position = o.optLong("position")
            it.duration = o.optLong("duration")
            it.lastWatched = o.optLong("last_watched")
            consider(it, latest, furthestFinished)
        }
        // "Mark as watched" lands in watched_items. The official app also writes a 100% progress
        // row, but other Nuvio apps (e.g. Nuvio Native Legacy) may write only the watched item,
        // so each one counts as a finished entry at its watched_at time. Only for titles that have
        // progress, like the app: a show only ever marked watched doesn't get an Up next card.
        val withProgress = java.util.HashSet<String?>(latest.keys)
        for (it in watchedItems(profile)) {
            if (withProgress.contains(it!!.contentId)) consider(it, latest, furthestFinished)
        }

        val recent = ArrayList<WatchCloud.Item?>(latest.values)
        java.util.Collections.sort<Item?>(
            recent,
            { a, b -> java.lang.Long.compare(b!!.lastWatched, a!!.lastWatched) },
        )
        val out = ArrayList<WatchCloud.Item?>()
        var lookups = 0
        for (it in recent) {
            if (out.size >= max) break
            if (!finished(it!!)) {
                if (it.position > 0) out.add(it)
                continue
            }
            val seed = furthestFinished.get(it.contentId)
            if (seed == null || !seed.baseId()!!.startsWith("tt") || lookups >= MAX_NEXT_UP_LOOKUPS)
                continue
            lookups++
            val next = nextUp(seed, it.lastWatched)
            if (next != null) out.add(next)
        }

        enrich(profile, out)
        saveCache(profile, out)
        return out
    }

    /**
     * The profile's watched items (marked watched or finished), as finished entries: full progress,
     * last watched = watched_at. Empty when they can't be loaded (the row then falls back to
     * progress alone).
     */
    @Throws(Exception::class)
    private fun watchedItems(profile: Int): List<WatchCloud.Item?> {
        val out = ArrayList<WatchCloud.Item?>()
        try {
            for (page in 1..MAX_WATCHED_PAGES) {
                val body =
                    JSONObject()
                        .put("p_profile_id", profile)
                        .put("p_page", page)
                        .put("p_page_size", WATCHED_PAGE_SIZE)
                val rows = JSONArray(rpc("sync_pull_watched_items", body))
                for (i in 0 until rows.length()) {
                    val o = rows.getJSONObject(i)
                    val it = WatchCloud.Item()
                    it.contentId = o!!.optString("content_id", "")
                    it.type = normalizeType(o.optString("content_type", "movie"))
                    it.season = if (o.isNull("season")) -1 else o.optInt("season", -1)
                    it.episode = if (o.isNull("episode")) -1 else o.optInt("episode", -1)
                    it.videoId =
                        if (it.isSeries && it.season >= 0 && it.episode >= 0)
                            it.contentId + ":" + it.season + ":" + it.episode
                        else it.contentId
                    it.position = 1
                    it.duration = 1
                    it.lastWatched = o.optLong("watched_at")
                    out.add(it)
                }
                if (rows.length() < WATCHED_PAGE_SIZE) break
            }
        } catch (e: WatchCloud.NotSignedInException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("NuvioCloud", "Couldn't load watched items", e)
        }

        return out
    }

    /**
     * The episode after `seed` (season 0 specials skipped), as an "Up next" card, or null when the
     * show has no further episode that has aired yet.
     */
    private fun nextUp(seed: WatchCloud.Item, lastWatched: Long): WatchCloud.Item? {
        val id = seed.baseId()
        val key = id + ":" + seed.season + ":" + seed.episode
        var cached: WatchCloud.Item?
        synchronized(nextUpCache) { cached = nextUpCache.get(key) }
        if (cached == null) {
            try {
                cached = fetchNextEpisode(id, seed.season, seed.episode)
            } catch (e: Exception) {
                return null // offline / Cinemeta down: no card this time
            }

            if (cached == null) return null
            synchronized(nextUpCache) { nextUpCache.put(key, cached) }
        }
        val it = WatchCloud.Item()
        it.contentId = id
        it.type = "series"
        it.videoId = cached!!.videoId
        it.season = cached!!.season
        it.episode = cached!!.episode
        it.title = cached!!.title
        it.poster = cached!!.poster
        it.upNext = true
        it.lastWatched = lastWatched
        return it
    }

    /**
     * Progress rows carry no title or artwork. Fill them from (1) a small on-device cache, (2) the
     * profile's Nuvio library, (3) Cinemeta for IMDb ids, (4) TMDB for tmdb: ids when a TMDB token
     * is set in the launcher's Suggestions settings.
     */
    private fun enrich(profile: Int, items: List<WatchCloud.Item?>?) {
        var meta: JSONObject?
        try {
            meta = JSONObject(prefs!!.getString(K_META, "{}")!!)
        } catch (e: Exception) {
            meta = JSONObject()
        }

        var library: Map<String?, Array<String?>?>? = null
        var changed = false

        for (it in items!!) {
            val id = it!!.baseId()
            val m = meta!!.optJSONObject(id)
            if (m != null) {
                it.title = m.optString("t", "")
                it.poster = m.optString("p", "")
                if (!it.title!!.isEmpty()) continue
            }
            var found: Array<String?>? = null
            if (library == null) library = libraryIndex(profile)
            found = library.get(id)
            if (found == null || found[1]!!.isEmpty()) {
                try {
                    val alt =
                        if (id!!.startsWith("tt")) cinemeta(it.isSeries, id)
                        else if (id.startsWith("tmdb:")) tmdb(it.isSeries, id.substring(5))
                        else null
                    if (alt != null) found = alt
                } catch (ignored: Exception) {
                    // Title stays empty; the card falls back to the content type.
                }
            }
            if (found != null) {
                it.title = found[0]
                it.poster = found[1]
                try {
                    meta.put(id!!, JSONObject().put("t", it.title).put("p", it.poster))
                    changed = true
                } catch (ignored: Exception) {}
            }
        }
        if (changed) prefs!!.edit()!!.putString(K_META, meta!!.toString())!!.apply()
    }

    /** content_id -> {name, poster} from the profile's Nuvio library (first 500 items). */
    private fun libraryIndex(profile: Int): Map<String?, Array<String?>?> {
        val map = HashMap<String?, Array<String?>?>()
        try {
            val body =
                JSONObject().put("p_profile_id", profile).put("p_limit", 500).put("p_offset", 0)
            val a = JSONArray(rpc("sync_pull_library", body))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val poster = if (o!!.isNull("poster")) "" else o.optString("poster", "")
                map.put(
                    o.optString("content_id"),
                    arrayOf<String?>(o.optString("name", ""), poster),
                )
            }
        } catch (ignored: Exception) {
            // The library is only a shortcut for titles/posters.
        }

        return map
    }

    @Throws(Exception::class)
    private fun tmdb(series: Boolean, tmdbId: String?): Array<String?>? {
        if (!Suggestions.hasToken(ctx)) return null
        val o = Suggestions.get(ctx, (if (series) "/tv/" else "/movie/") + tmdbId!!)
        val title = o.optString(if (series) "name" else "title", "")
        val path = if (o.isNull("poster_path")) "" else o.optString("poster_path", "")
        return arrayOf<String?>(
            title,
            if (path.isEmpty()) "" else "https://image.tmdb.org/t/p/w342" + path,
        )
    }

    // ------------------------------------------------------------------ session + HTTP

    /** Authenticated RPC; refreshes the session once if the access token was rejected. */
    @Throws(Exception::class)
    private fun rpc(name: String?, body: JSONObject?): String {
        val token = accessToken()
        try {
            return post("/rest/v1/rpc/" + name!!, body, token)
        } catch (e: WatchCloud.HttpException) {
            if (e.code != 401) throw e
            return post("/rest/v1/rpc/" + name!!, body, refresh())
        }
    }

    @Synchronized
    @Throws(Exception::class)
    private fun accessToken(): String {
        if (!isSignedIn()) throw WatchCloud.NotSignedInException("Nuvio")
        val access = prefs!!.getString(K_ACCESS, "")
        if (
            access!!.isEmpty() || System.currentTimeMillis() > prefs.getLong(K_EXPIRES, 0) - 60_000L
        ) {
            return refresh()
        }
        return access
    }

    @Synchronized
    @Throws(Exception::class)
    private fun refresh(): String {
        val rt = prefs!!.getString(K_REFRESH, "")
        if (rt!!.isEmpty()) throw WatchCloud.NotSignedInException("Nuvio")
        try {
            val j =
                JSONObject(
                    post(
                        "/auth/v1/token?grant_type=refresh_token",
                        JSONObject().put("refresh_token", rt),
                        null,
                    )
                )
            saveSession(j)
            return j.getString("access_token")
        } catch (e: WatchCloud.HttpException) {
            // 400/401: the refresh token is dead -> back to signed out (the popup shows the QR
            // again).
            // Anything else (5xx, 429, offline): keep the session and try again later.
            if (e.code == 400 || e.code == 401) {
                prefs.edit()!!.remove(K_ACCESS)!!.remove(K_REFRESH)!!.remove(K_EXPIRES)!!.apply()
                throw WatchCloud.NotSignedInException("Nuvio")
            }
            throw e
        }
    }

    @Throws(Exception::class)
    private fun saveSession(j: JSONObject) {
        val access = j.getString("access_token")
        var refresh: String? = j.optString("refresh_token", "")
        if (refresh!!.isEmpty()) refresh = prefs!!.getString(K_REFRESH, "")
        if (refresh!!.isEmpty()) throw IllegalStateException("Nuvio returned no refresh token")
        val expiresIn = j.optLong("expires_in", 3600)
        prefs!!
            .edit()!!
            .putString(K_ACCESS, access)!!
            .putString(K_REFRESH, refresh)!!
            .putLong(K_EXPIRES, System.currentTimeMillis() + expiresIn * 1000L)!!
            .apply()
    }

    companion object {

        val BASE = "https://api.nuvio.tv"
        /** Nuvio's public client key (published in its API docs; ships inside every Nuvio app). */
        val KEY = "sb_publishable_1Clq8rlTVACkdcZuqr6_AD__xUUC_EN"
        val PREFS = "nuvio_cloud"
        private val K_ACCESS = "access"
        private val K_REFRESH = "refresh"
        private val K_EXPIRES = "expires_at"
        private val K_PROFILE = "profile"
        private val K_META = "meta_cache"
        private val K_PROFILES = "profiles_cache"
        val MAX_PROFILES = WatchCloud.MAX_CACHED_PROFILES
        /** Nuvio marks >= 90% as watched (WatchProgress.COMPLETED_THRESHOLD). */
        val WATCHED_FRACTION = 0.90

        // ------------------------------------------------------------------ Nuvio apps (official +
        // linked forks)

        /** The official Nuvio TV app. Every com.nuvio.* package is always treated as Nuvio. */
        val OFFICIAL_PKG = "com.nuvio.tv"
        /** "settings" prefs: packages of Nuvio forks the user linked in Settings › Apps › Nuvio. */
        val PREF_LINKED = "nuvio_linked_apps"

        /** The official Nuvio namespace (built in, can't be unlinked). */
        fun isOfficial(pkg: String?): Boolean {
            return pkg != null && pkg.startsWith("com.nuvio.")
        }

        /**
         * Forks that sign in to the same Nuvio account (e.g. Nuvio Native Legacy), chosen by the
         * user.
         */
        fun linkedApps(c: Context): MutableSet<String?> {
            val s =
                c.getSharedPreferences("settings", Context.MODE_PRIVATE)!!.getStringSet(
                    PREF_LINKED,
                    null,
                )
            return if (s == null) HashSet<String?>() else HashSet<String?>(s)
        }

        fun setLinked(c: Context?, pkg: String?, linked: Boolean) {
            val s = linkedApps(c!!)
            if (linked) s.add(pkg) else s.remove(pkg)
            c.getSharedPreferences("settings", Context.MODE_PRIVATE)!!
                .edit()!!
                .putStringSet(PREF_LINKED, s)!!
                .apply()
        }

        /**
         * Whether this package shows Nuvio's continue watching: the official app or a linked fork.
         */
        fun isNuvioApp(c: Context?, pkg: String?): Boolean {
            return isOfficial(pkg) || (pkg != null && linkedApps(c!!).contains(pkg))
        }

        /**
         * The installed Nuvio app titles open in: the official one, else a linked fork; null when
         * none is installed.
         */
        fun installedApp(c: Context?): String? {
            val all = installedApps(c)
            return if (all.isEmpty()) null else all.get(0)
        }

        /**
         * Every installed Nuvio app: the official one first, then linked forks (A-Z by package).
         */
        fun installedApps(c: Context?): List<String?> {
            val out = ArrayList<String?>()
            if (Suggestions.installed(c!!, OFFICIAL_PKG)) out.add(OFFICIAL_PKG)
            val linked = linkedApps(c).filterNotNull().sorted()
            for (pkg in linked) if (!out.contains(pkg) && Suggestions.installed(c, pkg))
                out.add(pkg)
            return out
        }

        /**
         * Links that open a title in a Nuvio app, most exact first (the opener uses the first one
         * the app handles): Nuvio's own detail page, then the title's IMDb page, which forks like
         * Nuvio Native Legacy open instead of nuvio:// links.
         */
        fun titleLinks(series: Boolean, contentId: String?): List<String?> {
            val out = ArrayList<String?>()
            out.add(
                "nuvio://detail/" +
                    (if (series) "series" else "movie") +
                    "/" +
                    Uri.encode(contentId, ":")
            )
            val colon = contentId!!.indexOf(':')
            val base = if (colon >= 0) contentId.substring(0, colon) else contentId
            if (base.startsWith("tt")) out.add("https://www.imdb.com/title/" + base + "/")
            return out
        }

        /**
         * Adds one progress or watched entry: tracks each title's latest entry and furthest
         * finished episode.
         */
        private fun consider(
            it: WatchCloud.Item,
            latest: MutableMap<String?, WatchCloud.Item?>?,
            furthestFinished: MutableMap<String?, WatchCloud.Item?>?,
        ) {
            if (it.contentId!!.isEmpty()) return
            val prev = latest!!.get(it.contentId)
            if (
                (prev == null ||
                    it.lastWatched > prev.lastWatched ||
                    (it.lastWatched == prev.lastWatched && episodeOrder(it, prev) > 0))
            ) {
                latest.put(it.contentId, it)
            }
            if (it.isSeries && it.season > 0 && it.episode >= 0 && finished(it)) {
                val f = furthestFinished!!.get(it.contentId)
                if (f == null || episodeOrder(it, f) > 0) furthestFinished.put(it.contentId, it)
            }
        }

        private fun normalizeType(type: String?): String {
            return if ("tv".equals(type!!, ignoreCase = true)) "series"
            else type.lowercase(java.util.Locale.ROOT)
        }

        /** Watched-items pages read per refresh (900 each, like the Nuvio app's sync). */
        private val WATCHED_PAGE_SIZE = 900
        private val MAX_WATCHED_PAGES = 3

        /** Next-up lookups per refresh: each one asks Cinemeta for the show's episode list. */
        private val MAX_NEXT_UP_LOOKUPS = 8

        private fun finished(it: WatchCloud.Item): Boolean {
            return it.duration > 0 && it.fraction() >= WATCHED_FRACTION
        }

        private fun episodeOrder(a: WatchCloud.Item, b: WatchCloud.Item): Int {
            if (a.season != b.season) return Integer.compare(a.season, b.season)
            return Integer.compare(a.episode, b.episode)
        }

        @Throws(Exception::class)
        private fun fetchNextEpisode(imdbId: String?, season: Int, episode: Int): WatchCloud.Item? {
            val url = "https://v3-cinemeta.strem.io/meta/series/" + imdbId + ".json"
            val meta = JSONObject(WatchCloud.get(url)).optJSONObject("meta")
            if (meta == null) return null
            val videos = meta.optJSONArray("videos")
            if (videos == null) return null
            // Release dates are ISO strings; comparing the "yyyy-MM-dd" part is enough.
            val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
            day.setTimeZone(java.util.TimeZone.getTimeZone("UTC")!!)
            val today = day.format(java.util.Date())

            var best: JSONObject? = null
            var bestS = 0
            var bestE = 0
            for (i in 0 until videos.length()) {
                val v = videos.optJSONObject(i)
                if (v == null) continue
                val s = v.optInt("season", -1)
                val e = if (v.has("episode")) v.optInt("episode", -1) else v.optInt("number", -1)
                if (s <= 0 || e < 0) continue
                val after = s > season || (s == season && e > episode)
                if (!after) continue
                val released = v.optString("released", "")
                if (released.length < 10 || released.substring(0, 10).compareTo(today) > 0) continue
                if (best == null || s < bestS || (s == bestS && e < bestE)) {
                    best = v
                    bestS = s
                    bestE = e
                }
            }
            if (best == null) return null
            val next = WatchCloud.Item()
            next.videoId = best.optString("id", imdbId + ":" + bestS + ":" + bestE)
            next.season = bestS
            next.episode = bestE
            next.title = meta.optString("name", "")
            next.poster = meta.optString("poster", "")
            return next
        }

        @Throws(Exception::class)
        private fun cinemeta(series: Boolean, imdbId: String?): Array<String?>? {
            val url =
                "https://v3-cinemeta.strem.io/meta/" +
                    (if (series) "series" else "movie") +
                    "/" +
                    imdbId +
                    ".json"
            val meta = JSONObject(WatchCloud.get(url)).optJSONObject("meta")
            if (meta == null) return null
            return arrayOf<String?>(meta.optString("name", ""), meta.optString("poster", ""))
        }

        /**
         * POST to Nuvio. Unauthenticated calls send the public key as the bearer, like Nuvio's own
         * apps.
         */
        @Throws(Exception::class)
        private fun post(path: String?, body: JSONObject?, bearer: String?): String {
            val con = URL(BASE + path!!).openConnection() as HttpURLConnection?
            try {
                con!!.setRequestMethod("POST")
                con.setConnectTimeout(10000)
                con.setReadTimeout(15000)
                con.setDoOutput(true)
                con.setRequestProperty("apikey", KEY)
                con.setRequestProperty(
                    "Authorization",
                    "Bearer " + (if (bearer != null) bearer else KEY),
                )
                con.setRequestProperty("Content-Type", "application/json")
                con.setRequestProperty("Accept", "application/json")
                con.getOutputStream()!!.use({ os ->
                    os.write(
                        (if (body != null) body else JSONObject())
                            .toString()
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                })
                val code = con.getResponseCode()
                val `in` = if (code < 400) con.getInputStream() else con.getErrorStream()
                val text = if (`in` == null) "" else WatchCloud.read(`in`)
                if (code < 200 || code >= 300) throw WatchCloud.HttpException(code, text)
                return if (text.isEmpty()) "null" else text
            } finally {
                con!!.disconnect()
            }
        }
    }
}
