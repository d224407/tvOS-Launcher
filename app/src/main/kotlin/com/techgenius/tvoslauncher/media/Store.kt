package com.techgenius.tvoslauncher.media

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.home.noteLaunched
import com.techgenius.tvoslauncher.home.prepareForAppLaunch
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.profile.Profiles
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import org.json.JSONArray
import org.json.JSONObject

/** The Continue Watching list on disk (files/continue.json + artwork in files/cw/). */
object Store {
    val MAX = 20

    /** Newest first, as carousel items (pkg set, progress 0..1 or -1). */
    /** Titles not played again for this long drop off Continue Watching. */
    val EXPIRE_MS = 7L * 24 * 60 * 60 * 1000

    fun file(c: Context): File {
        return File(c.getFilesDir(), Profiles.continueFile(Profiles.current(c)!!.id!!))
    }

    @Synchronized
    fun read(c: Context?): JSONArray {
        try {
            return JSONArray(
                String(
                    Suggestions.readAll(FileInputStream(file(c!!))),
                    StandardCharsets.UTF_8!!,
                )
            )
        } catch (e: Exception) {
            return JSONArray()
        }
    }

    @Synchronized
    fun write(c: Context?, a: JSONArray?) {
        try {
            FileOutputStream(file(c!!))
                .use({ os -> os.write(a!!.toString().toByteArray(StandardCharsets.UTF_8)) })
        } catch (ignored: Exception) {}
    }

    fun text(m: MediaMetadata?, vararg keys: String?): String {
        for (k in keys) {
            val s = m!!.getText(k)
            if (s != null && s.length > 0) return s.toString()
        }
        return ""
    }

    @Synchronized
    fun record(c: Context?, pkg: String?, m: MediaMetadata?, s: PlaybackState?) {
        record(c, pkg, m, s, null)
    }

    @Synchronized
    fun record(
        c: Context?,
        pkg: String?,
        m: MediaMetadata?,
        s: PlaybackState?,
        queueTitle: CharSequence?,
    ) {
        if (pkg == null || pkg == c!!.getPackageName()) return
        var title: String? = ""
        var sub: String? = ""
        var dur = 0L
        if (m != null) {
            title =
                text(
                    m,
                    MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                    MediaMetadata.METADATA_KEY_TITLE,
                    MediaMetadata.METADATA_KEY_ALBUM,
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                    MediaMetadata.METADATA_KEY_ARTIST,
                    MediaMetadata.METADATA_KEY_WRITER,
                )
            sub =
                text(
                    m,
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                    MediaMetadata.METADATA_KEY_ARTIST,
                    MediaMetadata.METADATA_KEY_ALBUM,
                    MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION,
                )
            if (sub == title) sub = ""
            dur = m.getLong(MediaMetadata.METADATA_KEY_DURATION)
        }
        if (title!!.isEmpty() && queueTitle != null && queueTitle.length > 0) {
            title = queueTitle.toString().trim({ it <= ' ' })
        }
        if (title.isEmpty()) return
        var pos: Long = -1
        var state = PlaybackState.STATE_NONE
        if (s != null) {
            state = s.getState()
            pos = s.getPosition()
            if (state == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0) {
                pos +=
                    ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) *
                            s.getPlaybackSpeed())
                        .toLong()
            }
        }
        val key = pkg + "|" + title
        unmarkDismissed(c, key)
        val old = read(c)
        val out = JSONArray()
        var prev: JSONObject? = null
        for (i in 0 until old.length()) {
            val o = old.optJSONObject(i)
            if (o == null) continue
            if (key == o.optString("key")) prev = o else out.put(o)
        }
        if (prev != null) {
            val prevPos = prev.optLong("pos", -1L)
            val prevDur = prev.optLong("dur", 0L)
            if (dur <= 0 && prevDur > 0) dur = prevDur
            // When exiting a video player (Prime Video, HBO Max, TiviMate, ExoPlayer), the
            // player often resets
            // position to 0 / -1 on STATE_STOPPED / STATE_PAUSED / STATE_NONE right before
            // destroying the session.
            if (
                (prevPos > 5000L &&
                    ((pos <= 1000L ||
                        state == PlaybackState.STATE_STOPPED ||
                        state == PlaybackState.STATE_NONE ||
                        state == PlaybackState.STATE_ERROR)))
            ) {
                pos = prevPos
            }
            if (sub!!.isEmpty()) sub = prev.optString("sub", "")
        }
        // Finished (last 3%): drop it from the list.
        if (dur > 0 && pos > dur * 0.97) {
            write(c, out)
            return
        }
        try {
            var art: String? = if (prev != null) prev.optString("art") else ""
            var bmp: Bitmap? =
                if (m != null) m.getBitmap(MediaMetadata.METADATA_KEY_ART) else null
            if (bmp == null && m != null)
                bmp = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            if (bmp == null && m != null)
                bmp = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            if (bmp != null && bmp.getWidth() >= 64) {
                val dir = File(c.getFilesDir(), "cw")
                dir.mkdirs()
                val f = File(dir, Integer.toHexString(key.hashCode()) + ".jpg")
                val sc = Math.min(1f, 960f / bmp.getWidth())
                val small =
                    if (sc < 1f)
                        Bitmap.createScaledBitmap(
                            bmp,
                            Math.round(bmp.getWidth() * sc),
                            Math.round(bmp.getHeight() * sc),
                            true,
                        )
                    else bmp
                FileOutputStream(f)
                    .use({ os -> small.compress(Bitmap.CompressFormat.JPEG, 88, os) })
                art = f.getAbsolutePath()
            } else if (art!!.isEmpty() && m != null) {
                val uri =
                    text(
                        m,
                        MediaMetadata.METADATA_KEY_ART_URI,
                        MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                        MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
                    )
                if (
                    uri.startsWith("http") ||
                        uri.startsWith("content://") ||
                        uri.startsWith("android.resource://")
                ) {
                    art = uri
                }
            }
            var link: String? = if (prev != null) prev.optString("link", "") else ""
            val metaUri = if (m != null) text(m, MediaMetadata.METADATA_KEY_MEDIA_URI) else ""
            if (
                metaUri.startsWith("http") ||
                    metaUri.startsWith("vnd.youtube") ||
                    metaUri.contains("://")
            ) {
                link = metaUri
            }
            val artUri =
                if (m != null)
                    text(
                        m,
                        MediaMetadata.METADATA_KEY_ART_URI,
                        MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                        MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
                    )
                else ""
            val mediaId = if (m != null) text(m, MediaMetadata.METADATA_KEY_MEDIA_ID) else ""
            if (isYouTubePkg(pkg)) {
                var ytId: String? = extractYouTubeVideoId(metaUri)
                if (ytId!!.isEmpty()) ytId = extractYouTubeVideoId(artUri)
                if (ytId.isEmpty()) ytId = extractYouTubeVideoId(mediaId)
                if (!ytId.isEmpty()) {
                    link = "https://www.youtube.com/watch?v=" + ytId
                }
            }
            val e =
                JSONObject()
                    .put("key", key)
                    .put("pkg", pkg)
                    .put("title", title)
                    .put("sub", sub)
                    .put("art", art)
                    .put("pos", pos)
                    .put("dur", dur)
                    .put("ts", System.currentTimeMillis())
                    .put("link", link)
            val res = JSONArray().put(e)
            var i = 0
            while (i < out.length() && res!!.length() < MAX) {
                res.put(out.get(i))
                i++
            }
            write(c, res)

            if (isYouTubePkg(pkg) && link!!.isEmpty()) {
                val appCtx = c.getApplicationContext()
                val fKey = key
                val fTitle = title
                val fSub = sub
                Thread(
                        {
                            val resolvedId = searchYouTubeVideoId(fTitle, fSub)
                            if (!resolvedId.isEmpty()) {
                                updateLinkForKey(
                                    appCtx,
                                    fKey,
                                    "https://www.youtube.com/watch?v=" + resolvedId,
                                )
                            }
                        },
                        "yt-cw-resolve",
                    )
                    .start()
            }
        } catch (ignored: Exception) {}
    }

    @Synchronized
    fun updateLinkForKey(c: Context?, key: String?, link: String?) {
        if (key == null || link == null || link.isEmpty()) return
        try {
            val a = read(c)
            var changed = false
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i)
                if (o != null && key == o.optString("key")) {
                    o.put("link", link)
                    changed = true
                }
            }
            if (changed) write(c, a)
        } catch (ignored: Exception) {}
    }

    /** Drops entries last played more than 7 days ago (and their saved artwork). */
    @Synchronized
    fun pruneExpired(c: Context?): JSONArray {
        val a = read(c)
        val keep = JSONArray()
        val now = System.currentTimeMillis()
        var changed = false
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o == null) continue
            if (now - o.optLong("ts", now) > EXPIRE_MS) {
                changed = true
                val art = o.optString("art")
                if (art.startsWith("/")) File(art).delete()
            } else {
                keep.put(o)
            }
        }
        if (changed) write(c, keep)
        return keep
    }

    @Synchronized
    fun remove(c: Context?, key: String?) {
        remove(c, key, null, null)
    }

    @Synchronized
    fun remove(c: Context?, key: String?, pkg: String?, title: String?) {
        markDismissed(c, key)
        val altKey =
            if ((pkg != null && !pkg.isEmpty() && title != null && !title.isEmpty()))
                (pkg + "|" + title)
            else ""
        if (!altKey.isEmpty() && altKey != key) {
            markDismissed(c, altKey)
        }
        val old = read(c)
        val out = JSONArray()
        for (i in 0 until old.length()) {
            val o = old.optJSONObject(i)
            if (o == null) continue
            val ok = o.optString("key")
            if (key == ok || (!altKey.isEmpty() && altKey == ok)) continue
            out.put(o)
        }
        write(c, out)
    }

    internal fun getDismissedKeys(c: Context?): Set<String?> {
        if (c == null) return mutableSetOf<String?>()
        try {
            val pId = Profiles.current(c)!!.id
            return java.util.HashSet<String?>(
                c.getSharedPreferences("cw_dismissed", Context.MODE_PRIVATE)!!.getStringSet(
                    "keys_" + pId!!,
                    emptySet<String?>(),
                )!!
            )
        } catch (t: Throwable) {
            return emptySet<String?>()
        }
    }

    internal fun markDismissed(c: Context?, key: String?) {
        if (c == null || key == null || key.isEmpty()) return
        try {
            val pId = Profiles.current(c)!!.id
            val sp = c.getSharedPreferences("cw_dismissed", Context.MODE_PRIVATE)
            val cur =
                java.util.HashSet<String?>(
                    sp!!.getStringSet("keys_" + pId!!, emptySet<String?>())!!
                )
            cur.add(key)
            sp.edit()!!.putStringSet("keys_" + pId, cur)!!.apply()
        } catch (ignored: Throwable) {}
    }

    internal fun unmarkDismissed(c: Context?, key: String?) {
        if (c == null || key == null || key.isEmpty()) return
        try {
            val pId = Profiles.current(c)!!.id
            val sp = c.getSharedPreferences("cw_dismissed", Context.MODE_PRIVATE)
            val orig = sp!!.getStringSet("keys_" + pId!!, null)
            if (orig != null && orig.contains(key)) {
                val cur = java.util.HashSet<String?>(orig)
                cur.remove(key)
                sp.edit()!!.putStringSet("keys_" + pId, cur)!!.apply()
            }
        } catch (ignored: Throwable) {}
    }

    @Synchronized
    fun clear(c: Context?) {
        write(c, JSONArray())
    }

    fun list(c: Context?): List<Suggestions.Item?> {
        val a = pruneExpired(c)
        val dismissed = getDismissedKeys(c)
        val seenKeys = java.util.HashSet<String?>()
        val out = ArrayList<Suggestions.Item?>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o == null || !Suggestions.installed(c!!, o.optString("pkg"))) continue
            val k = o.optString("key")
            if (dismissed.contains(k) || !seenKeys.add(k)) continue
            val it = itemFromJson(o)
            out.add(it)
        }
        // Merge system Android TV Watch Next programs across installed apps
        for (wn in queryAllTvProviderWatchNext(c, 12)) {
            if (out.size >= MAX) break
            if (dismissed.contains(wn!!.key) || !seenKeys.add(wn.key)) continue
            out.add(wn)
        }
        return out
    }

    /**
     * Returns Continue Watching / Watch Next / Preview Channel items specifically for `pkg`
     * (combining MediaSession history + Android TV Watch Next + Android TV App Preview rows).
     */
    fun listForPackage(c: Context?, pkg: String?, max: Int): List<Suggestions.Item?> {
        if (c == null || pkg == null || pkg.isEmpty() || max <= 0)
            return emptyList<Suggestions.Item?>()
        val a = pruneExpired(c)
        val dismissed = getDismissedKeys(c)
        val seenTitles = java.util.HashSet<String?>()
        val out = ArrayList<Suggestions.Item?>()

        // 1. Active/recent MediaSession items recorded for this package
        var i = 0
        while (i < a.length() && out.size < max) {
            val o = a.optJSONObject(i)
            if (o == null) {
                i++
                continue
            }
            val oPkg = o.optString("pkg")
            if (!matchesPackage(pkg, oPkg)) {
                i++
                continue
            }
            val k = o.optString("key")
            val rawTitle = o.optString("title")
            val tNorm = normalizeTitleKey(rawTitle)
            if (
                (dismissed.contains(k) ||
                    dismissed.contains(pkg + "|" + rawTitle) ||
                    tNorm.isEmpty() ||
                    !seenTitles.add(tNorm))
            ) {
                i++
                continue
            }
            val it = itemFromJson(o)
            it.pkg = pkg
            out.add(it)
            i++
        }

        // 2. Android TV TvProvider (watch_next_programs + preview_programs for this package)
        if (out.size < max) {
            val tvItems = queryTvProviderForPackage(c, pkg, max * 2)
            for (tvIt in tvItems) {
                if (out.size >= max) break
                if (
                    dismissed.contains(tvIt!!.key) || dismissed.contains(pkg + "|" + tvIt.title)
                )
                    continue
                val tNorm = normalizeTitleKey(tvIt.title)
                if (tNorm.isEmpty() || !seenTitles.add(tNorm)) continue
                out.add(tvIt)
            }
        }
        return out
    }

    internal fun itemFromJson(o: JSONObject): Suggestions.Item {
        val it = Suggestions.Item()
        it.id = o.optString("key").hashCode()
        it.type = "continue"
        it.pkg = o.optString("pkg")
        it.key = o.optString("key")
        it.title = o.optString("title")
        it.overview = o.optString("sub")
        it.backdrop = o.optString("art")
        it.link = o.optString("link", "")
        it.year = ""
        it.genres = ""
        val pos = o.optLong("pos", -1)
        val dur = o.optLong("dur", 0)
        it.published = pos // store raw resume position (ms) for deep-link resume
        it.progress = if (dur > 0 && pos >= 0) Math.min(1f, pos / dur.toFloat()) else -1f
        it.remainingMin =
            if (dur > 0 && pos >= 0) Math.max(1, (dur - pos) / 60000).toInt() else -1
        return it
    }

    internal fun normalizeTitleKey(t: String?): String {
        return if (t == null) "" else t.trim({ it <= ' ' }).lowercase(java.util.Locale.ROOT)
    }

    internal fun matchesPackage(targetPkg: String?, candidatePkg: String?): Boolean {
        if (targetPkg == null || candidatePkg == null) return false
        if (targetPkg == candidatePkg) return true
        if (
            (("com.amazon.amazonvideo.livingroom" == targetPkg ||
                "com.amazon.avod.thirdpartyclient" == targetPkg) &&
                ("com.amazon.amazonvideo.livingroom" == candidatePkg ||
                    "com.amazon.avod.thirdpartyclient" == candidatePkg))
        ) {
            return true
        }
        if (
            (("com.wbd.stream" == targetPkg || "com.hbo.hbonow" == targetPkg) &&
                ("com.wbd.stream" == candidatePkg || "com.hbo.hbonow" == candidatePkg))
        ) {
            return true
        }
        return false
    }

    internal fun packageCandidates(pkg: String?): List<String?> {
        val list = ArrayList<String?>(2)
        list.add(pkg)
        if ("com.amazon.amazonvideo.livingroom" == pkg)
            list.add("com.amazon.avod.thirdpartyclient")
        else if ("com.amazon.avod.thirdpartyclient" == pkg)
            list.add("com.amazon.amazonvideo.livingroom")
        else if ("com.wbd.stream" == pkg) list.add("com.hbo.hbonow")
        else if ("com.hbo.hbonow" == pkg) list.add("com.wbd.stream")
        return list
    }

    internal class RawTvProgram {
        var id: Long = 0
        var pkg: String? = null
        var title: String? = null
        var sub: String? = null
        var art: String? = null
        var link: String? = null
        var pos: Long = 0
        var dur: Long = 0
        var engagementTs: Long = 0
        var weight: Int = 0
        var priorityBucket: Int =
            0 // 0 = watch_next, 1 = preview with progress, 2 = continue/recent channel, 3 =
              // general preview
    }

    fun queryAllTvProviderWatchNext(c: Context?, max: Int): List<Suggestions.Item?> {
        val out = ArrayList<Suggestions.Item?>()
        if (c == null || max <= 0) return out
        val rows = ArrayList<RawTvProgram?>()
        var cur: android.database.Cursor? = null
        try {
            val uri = android.net.Uri.parse("content://android.media.tv/watch_next_program")
            cur = c.getContentResolver()!!.query(uri, null, null, null, null)
            if (cur != null) {
                while (cur.moveToNext()) {
                    val pos = colLong(cur, "last_playback_position_millis", -1L)
                    if (colInt(cur, "browsable", 1) == 0 && pos <= 0) continue
                    val p = colStr(cur, "package_name")
                    if (p.isEmpty() || !Suggestions.installed(c, p)) continue
                    val r = parseTvProgramRow(cur, p, "", "", 0)
                    if (r != null) rows.add(r)
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w("tvOSLauncher", "watch_next_program query failed: " + t)
        } finally {
            if (cur != null) {
                try {
                    cur.close()
                } catch (ignored: Throwable) {}
            }
        }
        java.util.Collections.sort<RawTvProgram?>(
            rows,
            { a, b ->
                val cmp = java.lang.Long.compare(b!!.engagementTs, a!!.engagementTs)
                if (cmp != 0) cmp else java.lang.Long.compare(b.id, a.id)
            },
        )
        for (r in rows) {
            if (out.size >= max) break
            out.add(toSuggestionItem(r!!))
        }
        return out
    }

    internal fun isPriorityChannelName(dName: String?): Boolean {
        if (dName == null || dName.isEmpty()) return false
        val low = dName.lowercase(java.util.Locale.ROOT)
        return (low.contains("continue") ||
            low.contains("watch next") ||
            low.contains("resume") ||
            low.contains("recent") ||
            low.contains("history") ||
            low.contains("up next") ||
            low.contains("favorite") ||
            low.contains("devam") ||
            low.contains("son ") ||
            low.contains("favori") ||
            low.contains("시청") ||
            low.contains("продолж") ||
            low.contains("смотреть") ||
            low.contains("истор") ||
            low.contains("избран") ||
            low.contains("позже") ||
            low.contains("сейчас") ||
            low.contains("continu") ||
            low.contains("assistir") ||
            low.contains("weiter") ||
            low.contains("reprendre"))
    }

    internal fun collectChannelRow(
        chCur: android.database.Cursor?,
        channelIds: MutableList<Long?>?,
        channelNames: MutableMap<Long?, String?>?,
        channelLinks: MutableMap<Long?, String?>?,
        channelPriority: MutableMap<Long?, Boolean?>?,
    ) {
        val cid = colLong(chCur, "_id", -1L)
        if (cid < 0) return
        val dName = colStr(chCur, "display_name")
        val cLink = colStr(chCur, "app_link_intent_uri")
        if (!channelNames!!.containsKey(cid)) channelIds!!.add(cid)
        channelNames.put(cid, dName)
        channelLinks!!.put(cid, cLink)
        channelPriority!!.put(cid, isPriorityChannelName(dName))
    }

    internal fun collectPreviewProgramRows(
        ppCur: android.database.Cursor?,
        pkg: String?,
        filterByPkg: Boolean,
        channelNames: Map<Long?, String?>?,
        channelLinks: Map<Long?, String?>?,
        channelPriority: Map<Long?, Boolean?>?,
        seenPpIds: MutableSet<Long?>?,
        rows: MutableList<RawTvProgram?>?,
    ): Int {
        var added = 0
        if (ppCur == null) return 0
        while (ppCur.moveToNext()) {
            val cid = colLong(ppCur, "channel_id", -1L)
            val rowPkg = colStr(ppCur, "package_name")
            if (filterByPkg) {
                val pkgMatch = !rowPkg.isEmpty() && matchesPackage(pkg, rowPkg)
                val chMatch = channelNames!!.containsKey(cid)
                if (!pkgMatch && !chMatch) continue
            }
            val id = colLong(ppCur, "_id", -1L)
            if (id >= 0 && !seenPpIds!!.add(id)) continue

            var chName = channelNames!!.get(cid)
            if (chName == null) chName = ""
            var chLink = channelLinks!!.get(cid)
            if (chLink == null) chLink = ""
            val isPriCh = java.lang.Boolean.TRUE == channelPriority!!.get(cid)
            val pos = colLong(ppCur, "last_playback_position_millis", -1L)
            val effPkg = if (rowPkg.isEmpty()) pkg else rowPkg
            // YouTube publishes unrelated old recommended/trending videos in preview_program;
            // only include YouTube preview rows that have playback progress or a priority CW
            // channel.
            val isYouTube = effPkg!!.startsWith("com.google.android.youtube")
            if (isYouTube && pos <= 0 && !isPriCh) continue

            val bucket = if ((pos > 0)) 1 else (if (isPriCh) 2 else 3)
            val r = parseTvProgramRow(ppCur, pkg, chName, chLink, bucket)
            if (r != null) {
                rows!!.add(r)
                added++
            }
        }
        return added
    }

    fun queryTvProviderForPackage(
        c: Context?,
        pkg: String?,
        max: Int,
    ): List<Suggestions.Item?> {
        val out = ArrayList<Suggestions.Item?>()
        if (c == null || pkg == null || pkg.isEmpty() || max <= 0) return out
        val rows = ArrayList<RawTvProgram?>()
        val seenWnIds = java.util.HashSet<Long?>()

        // 1. Query watch_next_program unfiltered first (works with READ_TV_LISTINGS), then
        // ?package= fallback
        var wnMatched = 0
        var wnAllCur: android.database.Cursor? = null
        try {
            val wnUri = android.net.Uri.parse("content://android.media.tv/watch_next_program")
            wnAllCur = c.getContentResolver()!!.query(wnUri, null, null, null, null)
            if (wnAllCur != null) {
                while (wnAllCur.moveToNext()) {
                    val rowPkg = colStr(wnAllCur, "package_name")
                    if (!matchesPackage(pkg, rowPkg)) continue
                    val pos = colLong(wnAllCur, "last_playback_position_millis", -1L)
                    if (colInt(wnAllCur, "browsable", 1) == 0 && pos <= 0) continue
                    val id = colLong(wnAllCur, "_id", -1L)
                    if (id >= 0 && !seenWnIds.add(id)) continue
                    val r = parseTvProgramRow(wnAllCur, pkg, "", "", 0)
                    if (r != null) {
                        rows.add(r)
                        wnMatched++
                    }
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w(
                "tvOSLauncher",
                "watch_next_program query failed for " + pkg + ": " + t,
            )
        } finally {
            if (wnAllCur != null) {
                try {
                    wnAllCur.close()
                } catch (ignored: Throwable) {}
            }
        }

        if (wnMatched == 0) {
            for (queryPkg in packageCandidates(pkg)) {
                var wnCur: android.database.Cursor? = null
                try {
                    val wnUri =
                        android.net.Uri.parse("content://android.media.tv/watch_next_program")!!
                            .buildUpon()!!
                            .appendQueryParameter("package", queryPkg)!!
                            .build()
                    wnCur = c.getContentResolver()!!.query(wnUri, null, null, null, null)
                    if (wnCur != null) {
                        while (wnCur.moveToNext()) {
                            val pos = colLong(wnCur, "last_playback_position_millis", -1L)
                            if (colInt(wnCur, "browsable", 1) == 0 && pos <= 0) continue
                            val id = colLong(wnCur, "_id", -1L)
                            if (id >= 0 && !seenWnIds.add(id)) continue
                            val r = parseTvProgramRow(wnCur, pkg, "", "", 0)
                            if (r != null) rows.add(r)
                        }
                    }
                } catch (t: Throwable) {
                    android.util.Log.w(
                        "tvOSLauncher",
                        "watch_next_program?package query failed for " + queryPkg + ": " + t,
                    )
                } finally {
                    if (wnCur != null) {
                        try {
                            wnCur.close()
                        } catch (ignored: Throwable) {}
                    }
                }
            }
        }

        // 2. Query channels unfiltered first, then ?package= fallback
        val channelIds = ArrayList<Long?>()
        val channelNames = HashMap<Long?, String?>()
        val channelLinks = HashMap<Long?, String?>()
        val channelPriority = HashMap<Long?, Boolean?>()
        var chAllCur: android.database.Cursor? = null
        try {
            val chUri = android.net.Uri.parse("content://android.media.tv/channel")
            chAllCur = c.getContentResolver()!!.query(chUri, null, null, null, null)
            if (chAllCur != null) {
                while (chAllCur.moveToNext()) {
                    val rowPkg = colStr(chAllCur, "package_name")
                    if (!matchesPackage(pkg, rowPkg)) continue
                    collectChannelRow(
                        chAllCur,
                        channelIds,
                        channelNames,
                        channelLinks,
                        channelPriority,
                    )
                }
            }
        } catch (t: Throwable) {
            android.util.Log.w("tvOSLauncher", "channel query failed for " + pkg + ": " + t)
        } finally {
            if (chAllCur != null) {
                try {
                    chAllCur.close()
                } catch (ignored: Throwable) {}
            }
        }

        if (channelIds.isEmpty()) {
            for (queryPkg in packageCandidates(pkg)) {
                var chCur: android.database.Cursor? = null
                try {
                    val chUri =
                        android.net.Uri.parse("content://android.media.tv/channel")!!
                            .buildUpon()!!
                            .appendQueryParameter("package", queryPkg)!!
                            .build()
                    chCur = c.getContentResolver()!!.query(chUri, null, null, null, null)
                    if (chCur != null) {
                        while (chCur.moveToNext()) {
                            collectChannelRow(
                                chCur,
                                channelIds,
                                channelNames,
                                channelLinks,
                                channelPriority,
                            )
                        }
                    }
                } catch (t: Throwable) {
                    android.util.Log.w(
                        "tvOSLauncher",
                        "channel?package query failed for " + queryPkg + ": " + t,
                    )
                } finally {
                    if (chCur != null) {
                        try {
                            chCur.close()
                        } catch (ignored: Throwable) {}
                    }
                }
            }
        }

        // 3. Query preview_program per channel (?channel=<cid>) first (standard AOSP
        // READ_TV_LISTINGS URI),
        //    with unfiltered and ?package= fallbacks.
        val seenPpIds = java.util.HashSet<Long?>()
        var ppAdded = 0
        for (cidObj in channelIds) {
            var ppChCur: android.database.Cursor? = null
            try {
                val ppChUri =
                    android.net.Uri.parse("content://android.media.tv/preview_program")!!
                        .buildUpon()!!
                        .appendQueryParameter("channel", (cidObj).toString())!!
                        .build()
                ppChCur = c.getContentResolver()!!.query(ppChUri, null, null, null, null)
                ppAdded +=
                    collectPreviewProgramRows(
                        ppChCur,
                        pkg,
                        false,
                        channelNames,
                        channelLinks,
                        channelPriority,
                        seenPpIds,
                        rows,
                    )
            } catch (t: Throwable) {
                android.util.Log.w(
                    "tvOSLauncher",
                    "preview_program?channel query failed for cid=" + cidObj + ": " + t,
                )
            } finally {
                if (ppChCur != null) {
                    try {
                        ppChCur.close()
                    } catch (ignored: Throwable) {}
                }
            }
        }

        if (ppAdded == 0) {
            var ppAllCur: android.database.Cursor? = null
            try {
                val ppUri = android.net.Uri.parse("content://android.media.tv/preview_program")
                ppAllCur = c.getContentResolver()!!.query(ppUri, null, null, null, null)
                ppAdded +=
                    collectPreviewProgramRows(
                        ppAllCur,
                        pkg,
                        true,
                        channelNames,
                        channelLinks,
                        channelPriority,
                        seenPpIds,
                        rows,
                    )
            } catch (t: Throwable) {
                android.util.Log.w(
                    "tvOSLauncher",
                    "preview_program query failed for " + pkg + ": " + t,
                )
            } finally {
                if (ppAllCur != null) {
                    try {
                        ppAllCur.close()
                    } catch (ignored: Throwable) {}
                }
            }
        }

        if (ppAdded == 0) {
            for (queryPkg in packageCandidates(pkg)) {
                var ppCur: android.database.Cursor? = null
                try {
                    val ppUri =
                        android.net.Uri.parse("content://android.media.tv/preview_program")!!
                            .buildUpon()!!
                            .appendQueryParameter("package", queryPkg)!!
                            .build()
                    ppCur = c.getContentResolver()!!.query(ppUri, null, null, null, null)
                    collectPreviewProgramRows(
                        ppCur,
                        pkg,
                        false,
                        channelNames,
                        channelLinks,
                        channelPriority,
                        seenPpIds,
                        rows,
                    )
                } catch (t: Throwable) {
                    android.util.Log.w(
                        "tvOSLauncher",
                        "preview_program?package query failed for " + queryPkg + ": " + t,
                    )
                } finally {
                    if (ppCur != null) {
                        try {
                            ppCur.close()
                        } catch (ignored: Throwable) {}
                    }
                }
            }
        }

        java.util.Collections.sort<RawTvProgram?>(
            rows,
            { a, b ->
                val cmp = Integer.compare(a!!.priorityBucket, b!!.priorityBucket)
                if (cmp != 0) return@sort cmp
                if (a.priorityBucket == 0 || a.priorityBucket == 1) {
                    val eCmp = java.lang.Long.compare(b.engagementTs, a.engagementTs)
                    if (eCmp != 0) return@sort eCmp
                    return@sort java.lang.Long.compare(b.id, a.id)
                }
                val wCmp = Integer.compare(b.weight, a.weight)
                if (wCmp != 0) return@sort wCmp
                java.lang.Long.compare(a.id, b.id)
            },
        )

        for (r in rows) {
            if (out.size >= max) break
            out.add(toSuggestionItem(r!!))
        }
        return out
    }

    internal fun parseTvProgramRow(
        cur: android.database.Cursor?,
        pkg: String?,
        channelName: String?,
        channelLink: String?,
        bucket: Int,
    ): RawTvProgram? {
        var title: String? = colStr(cur, "title")
        var epTitle: String? = colStr(cur, "episode_title")
        val seasonNum = colStr(cur, "season_display_number")
        val epNum = colStr(cur, "episode_display_number")
        var shortDesc: String? = colStr(cur, "short_description")
        if (title!!.isEmpty() && !epTitle!!.isEmpty()) {
            title = epTitle
            epTitle = ""
        }
        if (title.isEmpty() && !shortDesc!!.isEmpty()) {
            title = shortDesc
            shortDesc = ""
        }
        if (title.isEmpty() && channelName != null && !channelName.isEmpty()) {
            title = channelName
        }
        if (title.isEmpty()) return null

        val pos = colLong(cur, "last_playback_position_millis", -1L)
        val dur = colLong(cur, "duration_millis", 0L)
        if (dur > 0 && pos > dur * 0.97) return null

        val subSb = StringBuilder()
        if (!seasonNum.isEmpty() && !epNum.isEmpty()) {
            subSb.append('S').append(seasonNum).append(" · E").append(epNum)
            if (!epTitle!!.isEmpty() && !epTitle.equals(title, ignoreCase = true)) {
                subSb.append(" · ").append(epTitle)
            }
        } else if (!epNum.isEmpty()) {
            subSb.append('E').append(epNum)
            if (!epTitle!!.isEmpty() && !epTitle.equals(title, ignoreCase = true)) {
                subSb.append(" · ").append(epTitle)
            }
        } else if (!epTitle!!.isEmpty() && !epTitle.equals(title, ignoreCase = true)) {
            subSb.append(epTitle)
        } else if (!shortDesc!!.isEmpty() && !shortDesc.equals(title, ignoreCase = true)) {
            subSb.append(shortDesc)
        } else if (
            channelName != null &&
                !channelName.isEmpty() &&
                !channelName.equals(title, ignoreCase = true)
        ) {
            subSb.append(channelName)
        }

        val thumbUri = colStr(cur, "thumbnail_uri")
        val posterUri = colStr(cur, "poster_art_uri")
        val logoUri = colStr(cur, "logo_uri")
        val art =
            if (!thumbUri.isEmpty()) thumbUri
            else (if (!posterUri.isEmpty()) posterUri else logoUri)

        var intentUri: String? = colStr(cur, "intent_uri")
        if (intentUri!!.isEmpty()) intentUri = colStr(cur, "preview_video_uri")
        if (intentUri.isEmpty() && channelLink != null) intentUri = channelLink

        val r = RawTvProgram()
        r.id = colLong(cur, "_id", 0L)
        r.pkg = pkg
        r.title = title
        r.sub = subSb.toString()
        r.art = art
        r.link = intentUri
        r.pos = pos
        r.dur = dur
        r.engagementTs = colLong(cur, "last_engagement_time_utc_millis", 0L)
        r.weight = colInt(cur, "weight", 0)
        r.priorityBucket = bucket
        return r
    }

    internal fun toSuggestionItem(r: RawTvProgram): Suggestions.Item {
        val it = Suggestions.Item()
        it.key = r.pkg + "|" + r.title
        it.id = it.key!!.hashCode()
        it.type = "continue"
        it.pkg = r.pkg
        it.title = r.title
        it.overview = if (r.sub != null) r.sub else ""
        it.backdrop = if (r.art != null) r.art else ""
        it.link = if (r.link != null) r.link else ""
        it.year = ""
        it.genres = ""
        it.published = r.pos
        it.progress = if (r.dur > 0 && r.pos > 0) Math.min(1f, r.pos / r.dur.toFloat()) else -1f
        it.remainingMin =
            if (r.dur > 0 && r.pos > 0) Math.max(1, (r.dur - r.pos) / 60000L).toInt() else -1
        return it
    }

    internal fun colStr(c: android.database.Cursor?, col: String?): String {
        try {
            val idx = c!!.getColumnIndex(col)
            if (idx >= 0 && !c.isNull(idx)) {
                val s = c.getString(idx)
                return if (s != null) s.trim({ it <= ' ' }) else ""
            }
        } catch (ignored: Throwable) {}

        return ""
    }

    internal fun colLong(c: android.database.Cursor?, col: String?, def: Long): Long {
        try {
            val idx = c!!.getColumnIndex(col)
            if (idx >= 0 && !c.isNull(idx)) {
                return c.getLong(idx)
            }
        } catch (ignored: Throwable) {}

        return def
    }

    internal fun colInt(c: android.database.Cursor?, col: String?, def: Int): Int {
        try {
            val idx = c!!.getColumnIndex(col)
            if (idx >= 0 && !c.isNull(idx)) {
                return c.getInt(idx)
            }
        } catch (ignored: Throwable) {}

        return def
    }

    fun isYouTubePkg(pkg: String?): Boolean {
        if (pkg == null) return false
        val p = pkg.lowercase(java.util.Locale.ROOT)
        return p.contains("youtube") ||
            p.contains("smarttube") ||
            p.contains("teamsmart.videomanager")
    }

    fun extractYouTubeVideoId(raw: String?): String {
        if (raw == null || raw.isEmpty()) return ""
        val s = raw.trim({ it <= ' ' })
        if (s.matches(("^[a-zA-Z0-9_-]{11}$").toRegex())) return s
        val mVi =
            java.util.regex.Pattern.compile(
                    "(?:/vi/|/vi_webp/|v=|youtu\\.be/|/embed/|/shorts/)([a-zA-Z0-9_-]{11})"
                )
                .matcher(s)
        if (mVi.find()) return mVi.group(1)
        return ""
    }

    fun searchYouTubeVideoId(title: String?, sub: String?): String {
        if (title == null || title.trim({ it <= ' ' }).isEmpty()) return ""
        var conn: java.net.HttpURLConnection? = null
        try {
            val q =
                title.trim({ it <= ' ' }) +
                    (if (sub != null && !sub.trim({ it <= ' ' }).isEmpty())
                        " " + sub.trim({ it <= ' ' })
                    else "")
            val urlStr =
                ("https://www.youtube.com/results?search_query=" +
                    java.net.URLEncoder.encode(q, "UTF-8") +
                    "&hl=en")
            conn = java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection?
            conn!!.setConnectTimeout(3500)
            conn.setReadTimeout(3500)
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36",
            )
            conn
                .getInputStream()!!
                .use({ `in` ->
                    val bytes = Suggestions.readAll(`in`)
                    val html = String(bytes, StandardCharsets.UTF_8!!)
                    val m =
                        java.util.regex.Pattern.compile("\"videoId\":\"([a-zA-Z0-9_-]{11})\"")
                            .matcher(html)
                    if (m.find()) {
                        return m.group(1)
                    }
                })
        } catch (ignored: Exception) {} finally {
            if (conn != null) conn.disconnect()
        }
        return ""
    }

    fun openContinueItem(
        host: MainActivity?,
        it: Suggestions.Item?,
        fallbackAppLaunch: Runnable?,
    ) {
        if (host == null || it == null) return
        val pkg = if (it.pkg != null) it.pkg else ""
        val existingLink = if (it.link != null) it.link!!.trim({ it <= ' ' }) else ""
        val posMs = it.published

        // 1. Handle Android TV TvContract intent_uri ("intent://...#Intent;...;end" or
        // "#Intent;...")
        if (existingLink.startsWith("intent:") || existingLink.contains("#Intent;")) {
            try {
                val parsed =
                    android.content.Intent.parseUri(
                        existingLink,
                        android.content.Intent.URI_INTENT_SCHEME,
                    )
                if (parsed != null) {
                    if (
                        parsed.getPackage() == null &&
                            parsed.getComponent() == null &&
                            !pkg!!.isEmpty()
                    ) {
                        parsed.setPackage(pkg)
                    }
                    host.prepareForAppLaunch()
                    if (Suggestions.start(host, parsed)) {
                        host.overridePendingTransition(
                            R.anim.app_open_enter,
                            R.anim.app_open_exit,
                        )
                        host.io.execute({ host.noteLaunched(pkg) })
                        return
                    }
                    if (parsed.getPackage() != null) {
                        parsed.setPackage(null)
                        if (Suggestions.start(host, parsed)) {
                            host.overridePendingTransition(
                                R.anim.app_open_enter,
                                R.anim.app_open_exit,
                            )
                            host.io.execute({ host.noteLaunched(pkg) })
                            return
                        }
                    }
                }
            } catch (ignored: Throwable) {}
        }

        if (isYouTubePkg(pkg)) {
            var ytId: String? = extractYouTubeVideoId(existingLink)
            if (ytId!!.isEmpty()) ytId = extractYouTubeVideoId(it.backdrop)
            if (!ytId.isEmpty()) {
                if (launchYouTubeVideo(host, pkg, ytId, posMs)) return
            }
            if (!existingLink.isEmpty() && !existingLink.startsWith("intent:")) {
                val viewIntent =
                    android.content
                        .Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(existingLink),
                        )
                        .setPackage(pkg)
                host.prepareForAppLaunch()
                if (Suggestions.start(host, viewIntent)) {
                    host.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                    host.io.execute({ host.noteLaunched(pkg) })
                    return
                }
            }
            // Resolve videoId asynchronously from title + channel name if not cached yet
            host.io.execute({
                val resolvedId = searchYouTubeVideoId(it.title, it.overview)
                if (!resolvedId.isEmpty()) {
                    updateLinkForKey(
                        host.getApplicationContext(),
                        it.key,
                        "https://www.youtube.com/watch?v=" + resolvedId,
                    )
                    it.link = "https://www.youtube.com/watch?v=" + resolvedId
                    host.handler.post({
                        if (
                            !launchYouTubeVideo(host, pkg, resolvedId, posMs) &&
                                fallbackAppLaunch != null
                        ) {
                            fallbackAppLaunch.run()
                        }
                    })
                } else {
                    host.handler.post({
                        val searchIntent =
                            android.content
                                .Intent(android.content.Intent.ACTION_SEARCH)
                                .setPackage(pkg)
                                .putExtra(android.app.SearchManager.QUERY, it.title)
                        host.prepareForAppLaunch()
                        if (Suggestions.start(host, searchIntent)) {
                            host.overridePendingTransition(
                                R.anim.app_open_enter,
                                R.anim.app_open_exit,
                            )
                            host.io.execute({ host.noteLaunched(pkg) })
                        } else if (fallbackAppLaunch != null) {
                            fallbackAppLaunch.run()
                        }
                    })
                }
            })
            return
        }

        if (!existingLink.isEmpty()) {
            try {
                val viewIntent =
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(existingLink),
                    )
                if (!pkg!!.isEmpty()) viewIntent.setPackage(pkg)
                host.prepareForAppLaunch()
                if (Suggestions.start(host, viewIntent)) {
                    host.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                    host.io.execute({ host.noteLaunched(pkg) })
                    return
                }
                if (!pkg.isEmpty()) {
                    viewIntent.setPackage(null)
                    if (Suggestions.start(host, viewIntent)) {
                        host.overridePendingTransition(
                            R.anim.app_open_enter,
                            R.anim.app_open_exit,
                        )
                        host.io.execute({ host.noteLaunched(pkg) })
                        return
                    }
                }
            } catch (ignored: Throwable) {}
        }
        if (fallbackAppLaunch != null) {
            fallbackAppLaunch.run()
        }
    }

    internal fun launchYouTubeVideo(
        host: MainActivity?,
        pkg: String?,
        videoId: String?,
        posMs: Long,
    ): Boolean {
        val resumeSec = if (posMs > 5000L) (posMs / 1000L) else 0L
        val watchUrl =
            ("https://www.youtube.com/watch?v=" +
                videoId +
                (if (resumeSec > 0) "&t=" + resumeSec + "s" else ""))
        val vndUrl =
            ("vnd.youtube://" + videoId + (if (resumeSec > 0) "?t=" + resumeSec else ""))
        val urls = arrayOf<String?>(watchUrl, vndUrl)
        for (u in urls) {
            val vi =
                android.content
                    .Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))
                    .setPackage(pkg)
            vi.putExtra("force_fullscreen", true)
            host!!.prepareForAppLaunch()
            if (Suggestions.start(host, vi)) {
                host.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                host.io.execute({ host.noteLaunched(pkg) })
                return true
            }
        }
        return false
    }
}
