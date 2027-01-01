package com.techgenius.tvoslauncher.wallpaper

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.home.match
import com.techgenius.tvoslauncher.home.setWallpaper
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.ui.I18n
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashMap
import java.util.Locale

// ---------------------------------------------------------------- Reddit Wallpapers Engine

internal fun CustomMedia.getRedditSubreddits(c: Context?, scope: String?): MutableSet<String?> {
    if (c == null || scope == null) return mutableSetOf<String?>("wallpapers")
    val raw = prefs(c)!!.getStringSet("reddit_subs_" + scope, null)
    if (raw == null || raw.isEmpty()) {
        val def = java.util.HashSet<String?>()
        def.add("wallpapers")
        def.add("EarthPorn")
        return def
    }
    return java.util.HashSet<String?>(raw)
}

internal fun CustomMedia.getAllKnownRedditSubreddits(c: Context?, scope: String?): List<String?> {
    val out = ArrayList<String?>(Arrays.asList<String?>(*DEFAULT_REDDIT_SUBS))
    val selected = getRedditSubreddits(c, scope)
    for (s in selected) {
        var exists = false
        for (d in out) {
            if (d!!.equals(s!!, ignoreCase = true)) {
                exists = true
                break
            }
        }
        if (!exists) out.add(s)
    }
    return out
}

internal fun CustomMedia.invalidateRedditDeckAndCache(c: Context?, scope: String?) {
    if (c != null && scope != null) {
        prefs(c)!!.edit()!!.putLong("reddit_wall_ts_" + scope, 0L)!!.apply()
    }
    synchronized(redditUrlDeckMap) {
        redditUrlDeckMap.remove(scope)
        redditDeckIdxMap.remove(scope)
        redditLastUrlMap.remove(scope)
    }
    synchronized(redditBmpMap) {
        redditBmpMap.remove(scope)
        redditLastFetchMap.remove(scope)
    }
}

internal fun CustomMedia.toggleRedditSubreddit(c: Context?, scope: String?, sub: String?) {
    if (c == null || scope == null || sub == null) return
    val clean = sub.trim({ it <= ' ' }).replaceFirst(("^/?r/").toRegex(), "")
    if (clean.isEmpty()) return
    val cur = getRedditSubreddits(c, scope)
    var match: String? = null
    for (s in cur) {
        if (s!!.equals(clean, ignoreCase = true)) {
            match = s
            break
        }
    }
    if (match != null) {
        if (cur.size > 1) cur.remove(match)
    } else {
        cur.add(clean)
    }
    prefs(c)!!.edit()!!.putStringSet("reddit_subs_" + scope, cur)!!.apply()
    invalidateRedditDeckAndCache(c, scope)
}

internal fun CustomMedia.addCustomRedditSubreddit(c: Context?, scope: String?, sub: String?) {
    if (c == null || scope == null || sub == null) return
    val clean =
        sub.trim({ it <= ' ' })
            .replaceFirst(("^/?r/").toRegex(), "")
            .replace(("[^a-zA-Z0-9_]").toRegex(), "")
    if (clean.isEmpty()) return
    val cur = getRedditSubreddits(c, scope)
    cur.add(clean)
    prefs(c)!!.edit()!!.putStringSet("reddit_subs_" + scope, cur)!!.apply()
    invalidateRedditDeckAndCache(c, scope)
}

internal fun CustomMedia.getRedditSubredditsSummary(c: Context?, scope: String?): String {
    val subs = getRedditSubreddits(c, scope)
    val sb = StringBuilder()
    var i = 0
    for (s in subs) {
        if (i > 0) sb.append(", ")
        sb.append("r/").append(s)
        i++
        if (i >= 3 && subs.size > 3) {
            sb.append(" +").append(subs.size - 3)
            break
        }
    }
    return sb.toString()
}

internal fun CustomMedia.getRedditIntervalMinutes(c: Context?, scope: String?): Int {
    if (c == null || scope == null) return 15
    return prefs(c)!!.getInt("reddit_interval_min_" + scope, 15)
}

internal fun CustomMedia.setRedditIntervalMinutes(c: Context?, scope: String?, mins: Int) {
    if (c == null || scope == null) return
    prefs(c)!!.edit()!!.putInt("reddit_interval_min_" + scope, mins)!!.apply()
}

internal fun CustomMedia.cycleRedditIntervalMinutes(c: Context?, scope: String?) {
    val cur = getRedditIntervalMinutes(c, scope)
    var next = REDDIT_INTERVAL_MINS[0]
    for (i in REDDIT_INTERVAL_MINS.indices) {
        if (REDDIT_INTERVAL_MINS[i] == cur) {
            next = REDDIT_INTERVAL_MINS[(i + 1) % REDDIT_INTERVAL_MINS.size]
            break
        }
    }
    setRedditIntervalMinutes(c, scope, next)
}

internal fun CustomMedia.getRedditIntervalLabel(c: Context?, scope: String?): String {
    val mins = getRedditIntervalMinutes(c, scope)
    if (mins >= 60 && mins % 60 == 0) {
        val hrs = mins / 60
        return hrs.toString() +
            " " +
            I18n.resourceString(
                c,
                if (hrs == 1) R.string.unit_hour_one else R.string.unit_hour_other,
            )
    }
    return mins.toString() +
        " " +
        I18n.resourceString(
            c,
            if (mins == 1) R.string.unit_minute_one else R.string.unit_minute_other,
        )
}

internal fun CustomMedia.isRedditChangeDue(c: Context?, scope: String?): Boolean {
    if (c == null || scope == null) return false
    val last = prefs(c)!!.getLong("reddit_wall_ts_" + scope, 0L)
    val intervalMs = Math.max(1, getRedditIntervalMinutes(c, scope)) * 60_000L
    return (System.currentTimeMillis() - last) >= intervalMs
}

internal fun CustomMedia.getRedditWallpaperTimestamp(c: Context?, scope: String?): Long {
    if (c == null || scope == null) return 0L
    return prefs(c)!!.getLong("reddit_wall_ts_" + scope, 0L)
}

internal fun CustomMedia.redditCacheFile(c: Context, scope: String?): File {
    val dir = File(c.getFilesDir(), "reddit_wallpapers")
    if (!dir.exists()) dir.mkdirs()
    return File(dir, "reddit_wall_" + scope + ".jpg")
}

internal fun CustomMedia.redditOrigCacheFile(c: Context, scope: String?): File {
    val dir = File(c.getFilesDir(), "reddit_wallpapers")
    if (!dir.exists()) dir.mkdirs()
    return File(dir, "reddit_wall_" + scope + "_orig.img")
}

internal fun CustomMedia.getRedditWallpaperBitmap(c: Context?, scope: String?, reqW: Int, reqH: Int): Bitmap? {
    if (c == null || scope == null) return null
    val now = System.currentTimeMillis()
    val intervalMin = getRedditIntervalMinutes(c, scope)
    val intervalMs = Math.max(1, intervalMin) * 60_000L
    var lastFetch: Long?
    var mem: Bitmap?
    synchronized(redditBmpMap) {
        mem = redditBmpMap.get(scope)
        lastFetch = redditLastFetchMap.get(scope)
    }
    if (mem == null || mem!!.isRecycled()) {
        val maxRes = isMaxResolutionWallpaperEnabled(c)
        val orig = redditOrigCacheFile(c, scope)
        val f = redditCacheFile(c, scope)
        val source = if ((maxRes && orig.exists() && orig.length() > 0)) orig else f
        if (source.exists() && source.length() > 0) {
            val bounds = getPreferredWallpaperBounds(c)
            val targetW = if (maxRes) Math.max(bounds[0], reqW) else Math.max(1280, reqW)
            val targetH = if (maxRes) Math.max(bounds[1], reqH) else Math.max(720, reqH)
            val disk = decodeBitmapFromFile(source, targetW, targetH)
            if (disk != null) {
                val diskTs =
                    prefs(c)!!.getLong("reddit_wall_ts_" + scope, source.lastModified())
                synchronized(redditBmpMap) {
                    redditBmpMap.put(scope, disk)
                    if (lastFetch == null) redditLastFetchMap.put(scope, diskTs)
                }
                mem = disk
                lastFetch = diskTs
            }
        }
    }
    if (mem == null || lastFetch == null || (now - lastFetch!! >= intervalMs)) {
        fetchNextRedditWallpaperAsync(c, scope, null)
    }
    return mem
}

internal fun CustomMedia.fetchNextRedditWallpaperAsync(c: Context?, scope: String?, onLoaded: Runnable?) {
    if (c == null || scope == null) return
    synchronized(redditFetchingMap) {
        if (onLoaded != null) {
            var q: MutableList<Runnable?>? = redditCallbacksMap[scope]
            if (q == null) {
                q = ArrayList<Runnable?>()
                redditCallbacksMap.put(scope, q)
            }
            q.add(onLoaded)
        }
        if (java.lang.Boolean.TRUE == redditFetchingMap.get(scope)) return
        redditFetchingMap.put(scope, true)
    }
    val appCtx = c.getApplicationContext()
    Thread(
            {
                try {
                    var deck: List<String?>?
                    var idx: Int
                    synchronized(redditUrlDeckMap) {
                        deck = redditUrlDeckMap.get(scope)
                        idx =
                            if (redditDeckIdxMap.containsKey(scope))
                                redditDeckIdxMap.get(scope)!!
                            else 0
                    }
                    if (deck == null || deck!!.isEmpty() || idx >= deck!!.size) {
                        deck = fetchRedditImageUrls(appCtx, scope)
                        Collections.shuffle(deck)
                        idx = 0
                        synchronized(redditUrlDeckMap) {
                            redditUrlDeckMap.put(scope, deck)
                            redditDeckIdxMap.put(scope, 0)
                        }
                    }
                    var rawBytes: ByteArray? = null
                    var downloaded: Bitmap? = null
                    var winningUrl: String? = null
                    var attempts = 0
                    while (deck != null && idx < deck!!.size && attempts < 10) {
                        val imgUrl = deck!!.get(idx)
                        idx++
                        attempts++
                        synchronized(redditUrlDeckMap) { redditDeckIdxMap.put(scope, idx) }
                        rawBytes = downloadWallpaperBytes(imgUrl)
                        val candidateBmp = decodeDownloadedWallpaperBytes(appCtx, rawBytes)
                        if (candidateBmp != null) {
                            if (candidateBmp.getWidth() < candidateBmp.getHeight()) {
                                candidateBmp.recycle()
                                continue
                            }
                            downloaded = candidateBmp
                            winningUrl = imgUrl
                            break
                        }
                    }
                    if (winningUrl != null) {
                        synchronized(redditUrlDeckMap) {
                            redditLastUrlMap.put(scope, winningUrl)
                        }
                    }
                    if (downloaded == null) {
                        // Fallback to curated landscape wallpapers if deck URLs failed
                        val fallbackUrls =
                            getFallbackRedditWallpaperUrls(
                                isMaxResolutionWallpaperEnabled(appCtx)
                            )
                        Collections.shuffle(fallbackUrls)
                        for (i in 0 until Math.min(4, fallbackUrls.size)) {
                            rawBytes = downloadWallpaperBytes(fallbackUrls.get(i))
                            downloaded = decodeDownloadedWallpaperBytes(appCtx, rawBytes)
                            if (downloaded != null) break
                        }
                    }
                    if (downloaded != null) {
                        val maxRes = isMaxResolutionWallpaperEnabled(appCtx)
                        val origOut = redditOrigCacheFile(appCtx!!, scope)
                        if (rawBytes != null && rawBytes.size > 0) {
                            try {
                                FileOutputStream(origOut)
                                    .use({ fos ->
                                        fos.write(rawBytes)
                                        fos.flush()
                                    })
                            } catch (ignored: Throwable) {
                                if (origOut.exists()) origOut.delete()
                            }
                        } else if (origOut.exists()) {
                            origOut.delete()
                        }
                        val cropped = scaleCenterCropOrFit(downloaded, 1920, 1080, true)
                        val out = redditCacheFile(appCtx, scope)
                        FileOutputStream(out)
                            .use({ fos ->
                                cropped!!.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                                fos.flush()
                            })
                        val activeBmp: Bitmap?
                        if (maxRes) {
                            activeBmp = downloaded
                            if (cropped != downloaded) cropped!!.recycle()
                        } else {
                            activeBmp = cropped
                            if (cropped != downloaded) downloaded.recycle()
                        }
                        val ts = System.currentTimeMillis()
                        prefs(appCtx)!!
                            .edit()!!
                            .putLong("reddit_wall_ts_" + scope, ts)!!
                            .apply()
                        synchronized(redditBmpMap) {
                            redditBmpMap.put(scope, activeBmp)
                            redditLastFetchMap.put(scope, ts)
                        }
                        val toRun: List<Runnable?>?
                        synchronized(redditFetchingMap) {
                            val q = redditCallbacksMap.remove(scope)
                            toRun =
                                if (q != null) ArrayList<Runnable?>(q)
                                else emptyList<Runnable?>()
                        }
                        android.os
                            .Handler(android.os.Looper.getMainLooper())
                            .post({
                                for (r in toRun!!) {
                                    try {
                                        r!!.run()
                                    } catch (ignored: Throwable) {}
                                }
                                val act = MainActivity.activeInstance
                                if (act != null) {
                                    if (
                                        SCOPE_SCENE == scope &&
                                            Scenes.isScenesLook(act) &&
                                            act.sceneHome != null
                                    ) {
                                        act.sceneHome!!.sceneView!!.onRedditWallpaperUpdated()
                                    } else if (
                                        SCOPE_CLASSIC == scope && !Scenes.isScenesLook(act)
                                    ) {
                                        act.setWallpaper(act.wallStyle)
                                    }
                                }
                            })
                    }
                } catch (ignored: Throwable) {} finally {
                    synchronized(redditFetchingMap) { redditFetchingMap.put(scope, false) }
                }
            },
            "reddit-wallpaper-fetch",
        )
        .start()
}

internal fun CustomMedia.extractRedditPostImageUrl(c: Context?, post: org.json.JSONObject?): String? {
    if (post == null || post.optBoolean("over_18", false) || post.optBoolean("nsfw", false)) {
        return null
    }
    var candidate: String? = null
    var landscapeOk = true
    val preview = post.optJSONObject("preview")
    if (preview != null) {
        val imgs = preview.optJSONArray("images")
        if (imgs != null && imgs.length() > 0) {
            val firstImg = imgs.optJSONObject(0)
            if (firstImg != null) {
                val source = firstImg.optJSONObject("source")
                if (source != null) {
                    val w = source.optInt("width", 0)
                    val h = source.optInt("height", 0)
                    if (w >= 1000 && w >= h) {
                        candidate = source.optString("url", "")
                    } else if (w > 0 && h > 0) {
                        landscapeOk = false
                    }
                }
            }
        }
    }
    if (!landscapeOk) return null
    val directUrl = post.optString("url_overridden_by_dest", post.optString("url", ""))
    val lower = directUrl.lowercase(java.util.Locale.US)
    val isDirectImage =
        (lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") ||
            lower.endsWith(".png") ||
            lower.endsWith(".webp") ||
            lower.contains("i.redd.it/") ||
            lower.contains("i.imgur.com/"))
    if (isDirectImage && !directUrl.isEmpty()) {
        candidate = directUrl
    }
    return if ((candidate != null && !candidate.isEmpty())) candidate.replace("&amp;", "&")
    else null
}

internal fun CustomMedia.fetchRedditImageUrls(c: Context?, scope: String?): List<String?> {
    val dedup = java.util.LinkedHashSet<String?>()
    val cleanSubs = ArrayList<String?>()
    for (rawSub in getRedditSubreddits(c, scope)) {
        if (rawSub == null) continue
        val s =
            rawSub
                .trim({ it <= ' ' })
                .replaceFirst(("^/?r/").toRegex(), "")
                .replace(("[^a-zA-Z0-9_]").toRegex(), "")
        if (!s.isEmpty() && !cleanSubs.contains(s)) cleanSubs.add(s)
    }
    if (cleanSubs.isEmpty()) {
        cleanSubs.add("wallpapers")
        cleanSubs.add("EarthPorn")
    }
    Collections.shuffle(cleanSubs)
    val subLimit = Math.min(4, cleanSubs.size)
    for (sIdx in 0 until subLimit) {
        val sub = cleanSubs.get(sIdx)
        var encSub: String?
        try {
            encSub = java.net.URLEncoder.encode(sub, "UTF-8")
        } catch (e: Exception) {
            encSub = sub
        }

        val endpoints =
            arrayOf<String?>(
                "https://arctic-shift.photon-reddit.com/api/posts/search?subreddit=" +
                    sub!!.lowercase(java.util.Locale.US) +
                    "&limit=40",
                "https://api.pullpush.io/reddit/search/submission/?subreddit=" +
                    encSub +
                    "&size=40&sort=desc",
                "https://meme-api.com/gimme/" + encSub + "/25",
                "https://www.reddit.com/r/" + encSub + "/hot.json?raw_json=1&limit=40",
            )
        for (apiUrl in endpoints) {
            val beforeCount = dedup.size
            var conn: java.net.HttpURLConnection? = null
            try {
                conn = java.net.URL(apiUrl).openConnection() as java.net.HttpURLConnection?
                conn!!.setInstanceFollowRedirects(true)
                conn.setConnectTimeout(8000)
                conn.setReadTimeout(8000)
                conn.setRequestProperty(
                    "User-Agent",
                    "android:com.techgenius.tvoslauncher:v2.3.0 (by /u/tvoslauncher)",
                )
                conn.setRequestProperty("Accept", "application/json,text/plain,*/*")
                if (conn.getResponseCode() != 200) continue
                val bytes: ByteArray?
                conn.getInputStream()!!.use({ `in` -> bytes = Suggestions.readAll(`in`) })
                val raw = String(bytes!!, java.nio.charset.StandardCharsets.UTF_8!!)
                if (raw.trim({ it <= ' ' }).startsWith("<")) continue
                val root = org.json.JSONObject(raw)
                val dataArr = root.optJSONArray("data")
                val memesArr = root.optJSONArray("memes")
                val dataObj = root.optJSONObject("data")
                val childrenArr =
                    if (dataObj != null) dataObj.optJSONArray("children") else null
                if (dataArr != null) {
                    for (i in 0 until dataArr.length()) {
                        val u = extractRedditPostImageUrl(c, dataArr.optJSONObject(i))
                        if (u != null) dedup.add(u)
                    }
                } else if (memesArr != null) {
                    for (i in 0 until memesArr.length()) {
                        val u = extractRedditPostImageUrl(c, memesArr.optJSONObject(i))
                        if (u != null) dedup.add(u)
                    }
                } else if (childrenArr != null) {
                    for (i in 0 until childrenArr.length()) {
                        val wrap = childrenArr.optJSONObject(i)
                        val u =
                            extractRedditPostImageUrl(
                                c,
                                if (wrap != null) wrap.optJSONObject("data") else null,
                            )
                        if (u != null) dedup.add(u)
                    }
                }
            } catch (ignored: Throwable) {} finally {
                if (conn != null) conn.disconnect()
            }
            if (dedup.size > beforeCount) break
        }
    }
    val lastUrl: String?
    synchronized(redditUrlDeckMap) { lastUrl = redditLastUrlMap.get(scope) }
    if (lastUrl != null && dedup.size > 1) {
        dedup.remove(lastUrl)
    }
    val urls = ArrayList<String?>(dedup)
    if (urls.isEmpty()) {
        urls.addAll(getFallbackRedditWallpaperUrls(isMaxResolutionWallpaperEnabled(c)))
    }
    return urls
}

internal fun CustomMedia.getFallbackRedditWallpaperUrls(maxRes: Boolean): List<String?> {
    val q = if (maxRes) "?w=3840&q=95&fit=crop" else "?w=1920&q=85&fit=crop"
    return ArrayList<String?>(
        Arrays.asList<String?>(
            "https://images.unsplash.com/photo-1506744038136-46273834b3fb" + q,
            "https://images.unsplash.com/photo-1470071459604-3b5ec3a7fe05" + q,
            "https://images.unsplash.com/photo-1464822759023-fed622ff2c3b" + q,
            "https://images.unsplash.com/photo-1519681393784-d120267933ba" + q,
            "https://images.unsplash.com/photo-1477959858617-67f85cf4f1df" + q,
            "https://images.unsplash.com/photo-1451187580459-43490279c0fa" + q,
            "https://images.unsplash.com/photo-1493246507139-91e8fad9978e" + q,
            "https://images.unsplash.com/photo-1507525428034-b723cf961d3e" + q,
        )
    )
}

internal fun CustomMedia.isRedditWallpaperActiveOnCurrentLook(c: Context?): Boolean {
    if (c == null) return false
    val scope = if (Scenes.isScenesLook(c)) SCOPE_SCENE else SCOPE_CLASSIC
    return (isCustomWallpaperEnabled(c, scope) &&
        getCustomWallpaperSubMode(c, scope) == CUSTOM_MODE_REDDIT)
}

internal fun CustomMedia.skipToNextRedditWallpaperOnCurrentLook(c: Context?, onUpdated: Runnable?) {
    if (c == null) return
    val scope = if (Scenes.isScenesLook(c)) SCOPE_SCENE else SCOPE_CLASSIC
    fetchNextRedditWallpaperAsync(c, scope, onUpdated)
}
